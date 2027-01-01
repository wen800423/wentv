package com.xingmu.tv.data;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLException;

import okhttp3.ConnectionSpec;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Small HTTP layer around OkHttp 3.12 (the last OkHttp line that runs on Android 4.4).
 */
public final class Http {

    public static final String UA = "Mozilla/5.0 (Linux; Android 9; TV) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/96.0.4664.104 Safari/537.36 XiaoChenTV/1.0";

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Charset GBK = Charset.forName("GBK");

    private static final OkHttpClient BASE = new OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionSpecs(Arrays.asList(
                    ConnectionSpec.MODERN_TLS,
                    ConnectionSpec.COMPATIBLE_TLS,
                    ConnectionSpec.CLEARTEXT))
            .build();

    private Http() {
    }

    public static String get(String url) throws IOException {
        return get(url, -1);
    }

    /**
     * @param readTimeoutSec positive to override the read timeout for this call, otherwise the default is used.
     */
    public static String get(String url, int readTimeoutSec) throws IOException {
        String fixed = url == null ? "" : url.trim();
        if (!fixed.startsWith("http://") && !fixed.startsWith("https://")) {
            throw new IOException("地址格式不正确");
        }
        OkHttpClient client = BASE;
        if (readTimeoutSec > 0) {
            client = BASE.newBuilder().readTimeout(readTimeoutSec, TimeUnit.SECONDS).build();
        }
        Request request;
        try {
            request = new Request.Builder()
                    .url(fixed)
                    .header("User-Agent", UA)
                    .header("Accept", "application/json,text/plain,*/*")
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6")
                    .build();
        } catch (IllegalArgumentException e) {
            throw new IOException("地址格式不正确");
        }
        try {
            Response response = client.newCall(request).execute();
            try {
                if (!response.isSuccessful()) {
                    throw new IOException("服务器返回 HTTP " + response.code());
                }
                ResponseBody body = response.body();
                if (body == null) return "";
                return decode(body.bytes());
            } finally {
                response.close();
            }
        } catch (UnknownHostException e) {
            throw new IOException("无法连接服务器（域名解析失败）", e);
        } catch (SocketTimeoutException e) {
            throw new IOException("连接超时，请检查网络后重试", e);
        } catch (SSLException e) {
            throw new IOException("安全连接失败（HTTPS/TLS 不兼容）", e);
        } catch (ConnectException e) {
            throw new IOException("无法连接服务器", e);
        } catch (IOException e) {
            if (e.getMessage() != null && (e.getMessage().startsWith("服务器") || e.getMessage().startsWith("连接")
                    || e.getMessage().startsWith("无法") || e.getMessage().startsWith("安全") || e.getMessage().startsWith("地址"))) {
                throw e;
            }
            String msg = e.getMessage();
            throw new IOException(msg == null || msg.isEmpty() ? "网络请求失败" : "网络请求失败：" + msg, e);
        }
    }

    private static String decode(byte[] bytes) {
        try {
            return UTF8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            // A few legacy MacCMS installs still emit GBK JSON.
            return new String(bytes, GBK);
        }
    }

    /** Resolves a possibly relative URL against a base URL. */
    public static String resolve(String base, String ref) {
        if (ref == null) return null;
        String r = ref.trim();
        if (r.isEmpty()) return r;
        if (r.startsWith("http://") || r.startsWith("https://")) return r;
        try {
            return new URL(new URL(base), r).toString();
        } catch (Exception e) {
            return r;
        }
    }

    public static String host(String url) {
        if (url == null) return "";
        try {
            String host = new URL(url).getHost();
            if (host == null) return "";
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (Exception e) {
            return "";
        }
    }

    public static String normalizeImage(String pic, String api) {
        if (pic == null) return "";
        String p = pic.trim();
        if (p.startsWith("//")) return "https:" + p;
        if (p.startsWith("http://") || p.startsWith("https://")) return p;
        if (p.startsWith("/") && api != null) {
            try {
                URL u = new URL(api);
                return u.getProtocol() + "://" + u.getHost() + p;
            } catch (Exception ignored) {
            }
        }
        return p;
    }
}
