package com.example.adblocker;

import org.junit.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;

import static org.junit.Assert.assertEquals;

public class DohFailureTest {
    @Test public void tlsProblemsAreReportedAsTls() {
        assertEquals(DohFailure.TLS, DohFailure.classify(new SSLHandshakeException("bad cert")));
        assertEquals(DohFailure.TLS, DohFailure.classify(new SSLPeerUnverifiedException("x")));
    }

    @Test public void wrappedTlsCauseIsFound() {
        assertEquals(DohFailure.TLS, DohFailure.classify(
                new IOException("wrapper", new SSLHandshakeException("inner"))));
    }

    @Test public void routingProblemsAreUnreachable() {
        assertEquals(DohFailure.UNREACHABLE, DohFailure.classify(new UnknownHostException("h")));
        assertEquals(DohFailure.UNREACHABLE, DohFailure.classify(new ConnectException("c")));
        assertEquals(DohFailure.UNREACHABLE, DohFailure.classify(new NoRouteToHostException("r")));
        assertEquals(DohFailure.UNREACHABLE, DohFailure.classify(new DohClient.NoNetworkException()));
    }

    @Test public void timeoutsAreTimeouts() {
        assertEquals(DohFailure.TIMEOUT, DohFailure.classify(new SocketTimeoutException("t")));
    }

    @Test public void protocolErrorsAreBadResponses() {
        assertEquals(DohFailure.BAD_RESPONSE, DohFailure.classify(new IOException("DoH returned HTTP 500")));
    }
}
