package com.example.adblocker;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLException;

/** Coarse, privacy-safe category of an encrypted DNS failure. Never carries hostnames. */
enum DohFailure {
    /** The network has no usable route to the DoH provider. */
    UNREACHABLE,
    /** TLS handshake or certificate validation failed (often a captive portal or interception). */
    TLS,
    /** The provider did not answer in time. */
    TIMEOUT,
    /** The provider answered, but not with a valid DNS message. */
    BAD_RESPONSE;

    static DohFailure classify(IOException failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof SSLException) return TLS;
            if (t instanceof SocketTimeoutException) return TIMEOUT;
            if (t instanceof UnknownHostException
                    || t instanceof ConnectException
                    || t instanceof NoRouteToHostException
                    || t instanceof DohClient.NoNetworkException) return UNREACHABLE;
        }
        return BAD_RESPONSE;
    }
}
