package com.example.adblocker;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import okhttp3.Protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class DohClientTest {
    /** Device QA: Quad9 answers HTTP/1.1 with 505, so HTTP/2 must be offered first. */
    @Test public void offersHttp2BeforeHttp11() {
        assertEquals(Protocol.HTTP_2, DohClient.PROTOCOLS.get(0));
        assertEquals(Protocol.HTTP_1_1, DohClient.PROTOCOLS.get(1));
        assertEquals(2, DohClient.PROTOCOLS.size());
    }

    @Test public void acceptsAPlainDnsMessage() throws IOException {
        DohClient.checkHeaders(200, "application/dns-message", null, 61);
        DohClient.checkHeaders(200, "Application/DNS-Message; charset=binary", "identity", -1);
    }

    @Test public void rejectsHttp505AndOtherStatuses() {
        expectRejected(505, "application/dns-message", null, 10);
        expectRejected(301, "application/dns-message", null, 10);
        expectRejected(204, "application/dns-message", null, 0);
    }

    @Test public void rejectsWrongTypeCompressionAndOversize() {
        expectRejected(200, null, null, 10);
        expectRejected(200, "text/html", null, 10);
        expectRejected(200, "application/dns-message", "gzip", 10);
        expectRejected(200, "application/dns-message", null, DnsTcpWire.MAX_DNS_RESPONSE + 1L);
    }

    @Test public void bodyLimitIsEnforcedWhileReading() throws IOException {
        byte[] ok = new byte[DnsTcpWire.MAX_DNS_RESPONSE];
        assertArrayEquals(ok, DohClient.readBounded(new ByteArrayInputStream(ok)));
        try {
            DohClient.readBounded(new ByteArrayInputStream(new byte[DnsTcpWire.MAX_DNS_RESPONSE + 1]));
            fail("oversized body accepted");
        } catch (IOException expected) {}
    }

    @Test public void replyMustMatchTheQuery() throws IOException {
        byte[] query = DnsPacket.buildQuery("example.com", 0x4a21);
        byte[] reply = DnsPacket.buildNxDomain(query, 0, query.length);
        assertArrayEquals(reply, DohClient.checkReply(query, reply));
        byte[] other = DnsPacket.buildQuery("example.com", 0x1111);
        try {
            DohClient.checkReply(other, reply);
            fail("mismatched reply accepted");
        } catch (IOException expected) {}
    }

    private static void expectRejected(int status, String type, String encoding, long length) {
        try {
            DohClient.checkHeaders(status, type, encoding, length);
            fail("accepted status=" + status + " type=" + type + " encoding=" + encoding);
        } catch (IOException expected) {}
    }
}
