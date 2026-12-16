package local.relaylab.stun;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

public final class StunMessage {

    public static final int HEADER_LEN = 20;
    public static final int COOKIE = 0x2112A442;

    public static final int METHOD_BINDING = 0x001;
    public static final int METHOD_ALLOCATE = 0x003;
    public static final int METHOD_REFRESH = 0x004;
    public static final int METHOD_SEND = 0x006;
    public static final int METHOD_DATA = 0x007;
    public static final int METHOD_CREATE_PERMISSION = 0x008;
    public static final int METHOD_CHANNEL_BIND = 0x009;

    public static final int CLASS_REQUEST = 0x0000;
    public static final int CLASS_INDICATION = 0x0010;
    public static final int CLASS_SUCCESS = 0x0100;
    public static final int CLASS_ERROR = 0x0110;

    public static final int ATTR_XOR_MAPPED_ADDRESS = 0x0020;
    public static final int ATTR_USERNAME = 0x0006;
    public static final int ATTR_MESSAGE_INTEGRITY = 0x0008;
    public static final int ATTR_ERROR_CODE = 0x0009;
    public static final int ATTR_REALM = 0x0014;
    public static final int ATTR_NONCE = 0x0015;
    public static final int ATTR_XOR_RELAYED_ADDRESS = 0x0016;
    public static final int ATTR_LIFETIME = 0x000D;
    public static final int ATTR_REQUESTED_TRANSPORT = 0x0019;
    public static final int ATTR_FINGERPRINT = 0x8028;
    public static final int ATTR_DATA = 0x0013;
    public static final int ATTR_XOR_PEER_ADDRESS = 0x0012;

    public final int type;
    public final int length;
    public final byte[] transactionId = new byte[12];
    public final List<Attr> attrs = new ArrayList<>();

    public static final class Attr {
        public final int type;
        public final byte[] value;
        public Attr(int type, byte[] value) { this.type = type; this.value = value; }
    }

    private StunMessage(int type, int length) {
        this.type = type;
        this.length = length;
    }

    public static StunMessage parse(byte[] data) {
        if (data == null || data.length < HEADER_LEN) {
            throw new StunFormatException("short packet: " + (data == null ? 0 : data.length));
        }
        ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN);
        int type = bb.getShort() & 0xFFFF;
        if ((type & 0xC000) != 0) {
            throw new StunFormatException("top two bits of type must be 0");
        }
        int length = bb.getShort() & 0xFFFF;
        if ((length % 4) != 0) {
            throw new StunFormatException("length not multiple of 4: " + length);
        }
        if (HEADER_LEN + length > data.length) {
            throw new StunFormatException("truncated: need " + (HEADER_LEN + length) + ", got " + data.length);
        }
        int cookie = bb.getInt();
        if (cookie != COOKIE) {
            throw new StunFormatException("bad cookie: 0x" + Integer.toHexString(cookie));
        }
        StunMessage m = new StunMessage(type, length);
        bb.get(m.transactionId);

        int pos = HEADER_LEN;
        int end = HEADER_LEN + length;
        while (pos < end) {
            if (pos + 4 > end) throw new StunFormatException("truncated attribute header");
            int at = bb.getShort(pos) & 0xFFFF;
            int al = bb.getShort(pos + 2) & 0xFFFF;
            pos += 4;
            if (pos + al > end) throw new StunFormatException("truncated attribute value");
            byte[] val = new byte[al];
            System.arraycopy(data, pos, val, 0, al);
            m.attrs.add(new Attr(at, val));
            int pad = (4 - (al % 4)) % 4;
            pos += al + pad;
        }
        return m;
    }

    public static byte[] build(int type, byte[] transactionId, List<Attr> attrs) {
        int len = 0;
        for (Attr a : attrs) {
            int pad = (4 - (a.value.length % 4)) % 4;
            len += 4 + a.value.length + pad;
        }
        ByteBuffer bb = ByteBuffer.allocate(HEADER_LEN + len).order(ByteOrder.BIG_ENDIAN);
        bb.putShort((short) type);
        bb.putShort((short) len);
        bb.putInt(COOKIE);
        bb.put(transactionId);
        for (Attr a : attrs) {
            bb.putShort((short) a.type);
            bb.putShort((short) a.value.length);
            bb.put(a.value);
            int pad = (4 - (a.value.length % 4)) % 4;
            for (int i = 0; i < pad; i++) bb.put((byte) 0);
        }
        return bb.array();
    }

    public int method() { return type & 0x3EEF; }
    public int msgClass() { return type & 0x0110; }

    public Attr attr(int type) {
        for (Attr a : attrs) if (a.type == type) return a;
        return null;
    }

    public String attrString(int type) {
        Attr a = attr(type);
        return a == null ? null : new String(a.value, java.nio.charset.StandardCharsets.UTF_8);
    }

    public Integer attrInt(int type) {
        Attr a = attr(type);
        if (a == null || a.value.length != 4) return null;
        return ByteBuffer.wrap(a.value).order(ByteOrder.BIG_ENDIAN).getInt();
    }

    public Integer errorCode() {
        Attr a = attr(ATTR_ERROR_CODE);
        if (a == null || a.value.length < 4) return null;
        int code = (a.value[2] & 0xFF) * 100 + (a.value[3] & 0xFF);
        return code;
    }

    public InetSocketAddress xorAddress(int attrType) {
        Attr a = attr(attrType);
        if (a == null || a.value.length < 8) return null;
        int family = a.value[1] & 0xFF;
        if (family != 0x01) return null;
        int port = ((a.value[2] & 0xFF) << 8 | (a.value[3] & 0xFF)) ^ (COOKIE >> 16);
        byte[] ip = new byte[4];
        for (int i = 0; i < 4; i++) {
            int key = (COOKIE >>> (24 - 8 * i)) & 0xFF;
            ip[i] = (byte) (a.value[4 + i] ^ key);
        }
        try {
            return new InetSocketAddress(InetAddress.getByAddress(ip), port);
        } catch (UnknownHostException e) {
            return null;
        }
    }

    public static final class StunFormatException extends RuntimeException {
        public StunFormatException(String msg) { super(msg); }
    }
}