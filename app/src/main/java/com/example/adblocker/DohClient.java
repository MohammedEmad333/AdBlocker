package com.example.adblocker;

import android.net.Network;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.ConnectionPool;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * DNS-over-HTTPS POST transport (RFC 8484).
 *
 * All connections use the chosen physical Network rather than the VPN's
 * virtual resolver: sockets come from the Network's socket factory and the
 * provider's hostname is resolved on that Network. The system trust store,
 * SNI and hostname verification stay enabled.
 *
 * OkHttp negotiates HTTP/2 with ALPN and falls back to HTTP/1.1. Android's
 * HttpURLConnection only speaks HTTP/1.1, which Quad9 now rejects with
 * HTTP 505, so encrypted DNS never started with that provider.
 */
final class DohClient {
    static final String ENDPOINT = DohProvider.endpoint(DohProvider.CLOUDFLARE);
    static final String MIME = "application/dns-message";
    private static final MediaType DNS_MESSAGE = MediaType.get(MIME);
    private static final int MAX_RESPONSE = DnsTcpWire.MAX_DNS_RESPONSE;
    /** HTTP/2 first; HTTP/1.1 stays available for providers without HTTP/2. */
    static final List<Protocol> PROTOCOLS =
            Arrays.asList(Protocol.HTTP_2, Protocol.HTTP_1_1);

    private static final Object CLIENT_LOCK = new Object();
    private static Network clientNetwork;
    private static OkHttpClient client;

    private DohClient() {}

    static byte[] query(Network network, byte[] dns, int timeoutMs) throws IOException {
        return query(network, dns, timeoutMs, DohProvider.CLOUDFLARE);
    }

    static byte[] query(Network network, byte[] dns, int timeoutMs, String provider)
            throws IOException {
        if (network == null) throw new NoNetworkException();
        if (dns == null || dns.length < 17 || dns.length > 4096)
            throw new IOException("Invalid DNS query length");
        OkHttpClient call = clientFor(network).newBuilder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build();
        Request request = new Request.Builder()
                .url(DohProvider.endpoint(provider))
                .header("Accept", MIME)
                // An explicit identity encoding also stops OkHttp's transparent gzip.
                .header("Accept-Encoding", "identity")
                .post(RequestBody.create(dns, DNS_MESSAGE))
                .build();
        try (Response response = call.newCall(request).execute()) {
            ResponseBody body = response.body();
            long declaredLength = body == null ? -1 : body.contentLength();
            checkHeaders(response.code(), response.header("Content-Type"),
                    response.header("Content-Encoding"), declaredLength);
            if (body == null) throw new IOException("DoH returned no body");
            return checkReply(dns, readBounded(body.byteStream()));
        }
    }

    /** One client per underlying network, so connections are reused between queries. */
    private static OkHttpClient clientFor(Network network) {
        synchronized (CLIENT_LOCK) {
            if (client != null && network.equals(clientNetwork)) return client;
            if (client != null) client.connectionPool().evictAll();
            clientNetwork = network;
            client = new OkHttpClient.Builder()
                    .socketFactory(network.getSocketFactory())
                    .dns(hostname -> {
                        InetAddress[] addresses = network.getAllByName(hostname);
                        return Arrays.asList(addresses);
                    })
                    .proxy(Proxy.NO_PROXY)
                    .protocols(PROTOCOLS)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .retryOnConnectionFailure(true)
                    .connectionPool(new ConnectionPool(2, 2, TimeUnit.MINUTES))
                    .build();
            return client;
        }
    }

    /** RFC 8484 response headers: 200, application/dns-message, no compression, bounded. */
    static void checkHeaders(int status, String contentType, String encoding,
                             long declaredLength) throws IOException {
        if (status != 200) throw new IOException("DoH returned HTTP " + status);
        if (contentType == null
                || !contentType.toLowerCase(Locale.ROOT).split(";", 2)[0]
                        .trim().equals(MIME))
            throw new IOException("DoH returned unexpected content type");
        if (encoding != null && !encoding.equalsIgnoreCase("identity"))
            throw new IOException("DoH returned encoded DNS data");
        if (declaredLength > MAX_RESPONSE)
            throw new IOException("DoH response too large");
    }

    static byte[] readBounded(InputStream in) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (output.size() + read > MAX_RESPONSE)
                throw new IOException("DoH response too large");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    static byte[] checkReply(byte[] query, byte[] response) throws IOException {
        if (!DohReplyPolicy.isAcceptable(query, response))
            throw new IOException("DoH returned incomplete or mismatched DNS reply");
        return response;
    }

    static boolean probe(Network network) {
        return probe(network, DohProvider.CLOUDFLARE);
    }

    static boolean probe(Network network, String provider) {
        return probeFailure(network, provider) == null;
    }

    /** Returns null when the provider answered, otherwise why it did not. */
    static DohFailure probeFailure(Network network, String provider) {
        try {
            byte[] query = DnsPacket.buildQuery("example.com", 0x4a21);
            return query(network, query, 4000, provider) != null ? null : DohFailure.BAD_RESPONSE;
        } catch (IOException e) {
            return DohFailure.classify(e);
        }
    }

    /** Thrown when no non-VPN network is available to carry encrypted DNS. */
    static final class NoNetworkException extends IOException {
        NoNetworkException() { super("No underlying network"); }
    }
}
