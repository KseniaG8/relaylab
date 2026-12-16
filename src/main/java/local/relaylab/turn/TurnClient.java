package local.relaylab.turn;

import local.relaylab.stun.StunCrypto;
import local.relaylab.stun.StunMessage;
import local.relaylab.stun.StunMessage.Attr;

import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

public final class TurnClient implements AutoCloseable {

    private static final SecureRandom RANDOM = new SecureRandom();

    public final String name;
    public final DatagramSocket socket;
    private final InetSocketAddress server;
    private final String username;
    private final String password;
    private final String realmDefault;

    public InetSocketAddress relayedAddress;
    public InetSocketAddress mappedAddress;
    public int lifetimeSeconds = -1;
    public String realm;
    public String nonce;

    public TurnClient(String name, String serverHost, int serverPort,
                      String username, String password, String realmDefault) throws IOException {
        this.name = name;
        this.socket = new DatagramSocket(new InetSocketAddress("0.0.0.0", 0));
        this.socket.setSoTimeout(1000);
        this.server = new InetSocketAddress(InetAddress.getByName(serverHost), serverPort);
        this.username = username;
        this.password = password;
        this.realmDefault = realmDefault;
    }

    public int localPort() { return socket.getLocalPort(); }

    @Override
    public void close() { socket.close(); }

    public void allocate() throws IOException {
        byte[] tx1 = newTx();
        List<Attr> attrs1 = new ArrayList<>();
        attrs1.add(requestedTransportUdp());
        byte[] pkt1 = StunMessage.build(StunMessage.METHOD_ALLOCATE | StunMessage.CLASS_REQUEST, tx1, attrs1);

        StunMessage resp1 = sendAndReceive(pkt1, tx1, 3);
        if (resp1 == null) throw new IOException(name + ": no response to initial Allocate");
        if (resp1.msgClass() == StunMessage.CLASS_SUCCESS) {
            parseSuccessAllocate(resp1);
            return;
        }
        Integer code = resp1.errorCode();
        if (code == null || code != 401) {
            throw new IOException(name + ": unexpected response, code=" + code);
        }
        realm = resp1.attrString(StunMessage.ATTR_REALM);
        nonce = resp1.attrString(StunMessage.ATTR_NONCE);
        if (realm == null || nonce == null) {
            throw new IOException(name + ": 401 without REALM/NONCE");
        }

        StunMessage resp2 = allocateWithAuth();
        if (resp2.msgClass() == StunMessage.CLASS_SUCCESS) {
            parseSuccessAllocate(resp2);
            return;
        }
        Integer code2 = resp2.errorCode();
        if (code2 != null && code2 == 438) {
            nonce = resp2.attrString(StunMessage.ATTR_NONCE);
            if (nonce == null) throw new IOException(name + ": 438 without new NONCE");
            StunMessage resp3 = allocateWithAuth();
            if (resp3.msgClass() == StunMessage.CLASS_SUCCESS) {
                parseSuccessAllocate(resp3);
                return;
            }
            throw new IOException(name + ": Allocate failed after 438 retry, code=" + resp3.errorCode());
        }
        throw new IOException(name + ": Allocate failed, code=" + code2);
    }

    private StunMessage allocateWithAuth() throws IOException {
        byte[] tx = newTx();
        List<Attr> attrs = new ArrayList<>();
        attrs.add(requestedTransportUdp());
        attrs.add(new Attr(StunMessage.ATTR_USERNAME, username.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        attrs.add(new Attr(StunMessage.ATTR_REALM, realm.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        attrs.add(new Attr(StunMessage.ATTR_NONCE, nonce.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        byte[] pkt = buildWithIntegrity(
                StunMessage.METHOD_ALLOCATE | StunMessage.CLASS_REQUEST, tx, attrs);
        StunMessage resp = sendAndReceive(pkt, tx, 5);
        if (resp == null) throw new IOException(name + ": no response to authenticated Allocate");
        return resp;
    }

    private void parseSuccessAllocate(StunMessage resp) {
        mappedAddress = resp.xorAddress(StunMessage.ATTR_XOR_MAPPED_ADDRESS);
        relayedAddress = resp.xorAddress(StunMessage.ATTR_XOR_RELAYED_ADDRESS);
        Integer lt = resp.attrInt(StunMessage.ATTR_LIFETIME);
        lifetimeSeconds = lt == null ? -1 : lt;
        if (relayedAddress == null) {
            throw new IllegalStateException(name + ": success Allocate without XOR-RELAYED-ADDRESS");
        }
    }

    public void createPermission(InetSocketAddress peer) throws IOException {
        byte[] tx = newTx();
        List<Attr> attrs = new ArrayList<>();
        attrs.add(new Attr(StunMessage.ATTR_XOR_PEER_ADDRESS, xorEncode(peer)));
        attrs.add(new Attr(StunMessage.ATTR_USERNAME, username.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        attrs.add(new Attr(StunMessage.ATTR_REALM, realm.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        attrs.add(new Attr(StunMessage.ATTR_NONCE, nonce.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        byte[] pkt = buildWithIntegrity(
                StunMessage.METHOD_CREATE_PERMISSION | StunMessage.CLASS_REQUEST, tx, attrs);
        StunMessage resp = sendAndReceive(pkt, tx, 5);
        if (resp == null) throw new IOException(name + ": no response to CreatePermission");
        Integer code = resp.errorCode();
        if (code != null && code == 438) {
            nonce = resp.attrString(StunMessage.ATTR_NONCE);
            createPermission(peer);
            return;
        }
        if (resp.msgClass() != StunMessage.CLASS_SUCCESS) {
            throw new IOException(name + ": CreatePermission failed, code=" + code);
        }
    }

    public void sendToPeer(InetSocketAddress peer, byte[] payload) throws IOException {
        byte[] tx = newTx();
        List<Attr> attrs = new ArrayList<>();
        attrs.add(new Attr(StunMessage.ATTR_XOR_PEER_ADDRESS, xorEncode(peer)));
        attrs.add(new Attr(StunMessage.ATTR_DATA, payload));
        byte[] pkt = StunMessage.build(StunMessage.METHOD_SEND | StunMessage.CLASS_INDICATION, tx, attrs);
        socket.send(new DatagramPacket(pkt, pkt.length, server));
    }

    public IncomingData receiveData(int timeoutMs) throws IOException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            int remaining = (int) Math.max(1, deadline - System.currentTimeMillis());
            socket.setSoTimeout(remaining);
            byte[] buf = new byte[1500];
            DatagramPacket in = new DatagramPacket(buf, buf.length);
            try {
                socket.receive(in);
            } catch (SocketTimeoutException e) {
                return null;
            }
            byte[] data = new byte[in.getLength()];
            System.arraycopy(in.getData(), 0, data, 0, in.getLength());
            StunMessage m;
            try {
                m = StunMessage.parse(data);
            } catch (StunMessage.StunFormatException e) {
                continue;
            }
            if (m.method() == StunMessage.METHOD_DATA && m.msgClass() == StunMessage.CLASS_INDICATION) {
                Attr dataAttr = m.attr(StunMessage.ATTR_DATA);
                Attr peerAttr = m.attr(StunMessage.ATTR_XOR_PEER_ADDRESS);
                if (dataAttr != null) {
                    InetSocketAddress peer = peerAttr != null ? decodeXorAddress(peerAttr) : null;
                    return new IncomingData(peer, dataAttr.value);
                }
            }
        }
        return null;
    }

    public static final class IncomingData {
        public final InetSocketAddress peer;
        public final byte[] data;
        public IncomingData(InetSocketAddress peer, byte[] data) { this.peer = peer; this.data = data; }
    }

    public int refresh(int requestedLifetime) throws IOException {
        byte[] tx = newTx();
        List<Attr> attrs = new ArrayList<>();
        attrs.add(new Attr(StunMessage.ATTR_LIFETIME, intBytes(requestedLifetime)));
        attrs.add(new Attr(StunMessage.ATTR_USERNAME, username.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        attrs.add(new Attr(StunMessage.ATTR_REALM, realm.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        attrs.add(new Attr(StunMessage.ATTR_NONCE, nonce.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        byte[] pkt = buildWithIntegrity(
                StunMessage.METHOD_REFRESH | StunMessage.CLASS_REQUEST, tx, attrs);
        StunMessage resp = sendAndReceive(pkt, tx, 5);
        if (resp == null) throw new IOException(name + ": no response to Refresh");
        Integer code = resp.errorCode();
        if (code != null && code == 438) {
            nonce = resp.attrString(StunMessage.ATTR_NONCE);
            return refresh(requestedLifetime);
        }
        if (resp.msgClass() == StunMessage.CLASS_SUCCESS) {
            Integer lt = resp.attrInt(StunMessage.ATTR_LIFETIME);
            return lt == null ? -1 : lt;
        }
        throw new IOException(name + ": Refresh failed, code=" + code);
    }

    private StunMessage sendAndReceive(byte[] pkt, byte[] tx, int maxRetries) throws IOException {
        int rtoMs = 500;
        for (int i = 0; i < maxRetries; i++) {
            socket.send(new DatagramPacket(pkt, pkt.length, server));
            long deadline = System.currentTimeMillis() + rtoMs;
            while (System.currentTimeMillis() < deadline) {
                socket.setSoTimeout((int) Math.max(1, deadline - System.currentTimeMillis()));
                byte[] buf = new byte[1500];
                DatagramPacket in = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(in);
                } catch (SocketTimeoutException e) {
                    break;
                }
                byte[] data = new byte[in.getLength()];
                System.arraycopy(in.getData(), 0, data, 0, in.getLength());
                StunMessage m;
                try {
                    m = StunMessage.parse(data);
                } catch (StunMessage.StunFormatException e) {
                    continue;
                }
                if (java.util.Arrays.equals(m.transactionId, tx)) {
                    return m;
                }
            }
            rtoMs *= 2;
        }
        return null;
    }

    private byte[] buildWithIntegrity(int type, byte[] tx, List<Attr> attrs) {
        List<Attr> withoutMi = new ArrayList<>(attrs);
        byte[] pktWithoutMi = StunMessage.build(type, tx, withoutMi);

        byte[] pktForHmac = pktWithoutMi.clone();
        int oldLen = ((pktForHmac[2] & 0xFF) << 8) | (pktForHmac[3] & 0xFF);
        int newLen = oldLen + 24;
        pktForHmac[2] = (byte) ((newLen >> 8) & 0xFF);
        pktForHmac[3] = (byte) (newLen & 0xFF);

        String keySrc = username + ":" + realm + ":" + password;
        byte[] key = md5(keySrc.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] hmac = StunCrypto.hmacSha1(key, pktForHmac);

        List<Attr> withMi = new ArrayList<>(attrs);
        withMi.add(new Attr(StunMessage.ATTR_MESSAGE_INTEGRITY, hmac));
        return StunMessage.build(type, tx, withMi);
    }

    private static byte[] md5(byte[] data) {
        try { return java.security.MessageDigest.getInstance("MD5").digest(data); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private static Attr requestedTransportUdp() {
        return new Attr(StunMessage.ATTR_REQUESTED_TRANSPORT, new byte[]{17, 0, 0, 0});
    }

    private static byte[] intBytes(int v) {
        return ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array();
    }

    private static byte[] newTx() {
        byte[] tx = new byte[12];
        RANDOM.nextBytes(tx);
        return tx;
    }

    private static byte[] xorEncode(InetSocketAddress addr) {
        byte[] ip = addr.getAddress().getAddress();
        int port = addr.getPort();
        ByteBuffer bb = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
        bb.put((byte) 0x00);
        bb.put((byte) 0x01);
        bb.putShort((short) (port ^ (StunMessage.COOKIE >> 16)));
        for (int i = 0; i < 4; i++) {
            int key = (StunMessage.COOKIE >>> (24 - 8 * i)) & 0xFF;
            bb.put((byte) (ip[i] ^ key));
        }
        return bb.array();
    }

    private static InetSocketAddress decodeXorAddress(Attr a) {
        if (a.value.length < 8) return null;
        int family = a.value[1] & 0xFF;
        if (family != 0x01) return null;
        int port = ((a.value[2] & 0xFF) << 8 | (a.value[3] & 0xFF)) ^ (StunMessage.COOKIE >> 16);
        byte[] ip = new byte[4];
        for (int i = 0; i < 4; i++) {
            int key = (StunMessage.COOKIE >>> (24 - 8 * i)) & 0xFF;
            ip[i] = (byte) (a.value[4 + i] ^ key);
        }
        try {
            return new InetSocketAddress(InetAddress.getByAddress(ip), port);
        } catch (UnknownHostException e) {
            return null;
        }
    }
}