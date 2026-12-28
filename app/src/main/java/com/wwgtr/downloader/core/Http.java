package com.wwgtr.downloader.core;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

public final class Http {
    private Http() {}

    /** Opens a GET request, following redirects also between http and https. */
    public static HttpURLConnection get(String url, Map<String, String> headers, String range) throws IOException {
        URL u = new URL(url);
        for (int hop = 0; hop < 10; hop++) {
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            // compressed bodies would break byte ranges
            c.setRequestProperty("Accept-Encoding", "identity");
            for (Map.Entry<String, String> h : headers.entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
            if (range != null) c.setRequestProperty("Range", range);
            int code = c.getResponseCode();
            String next = c.getHeaderField("Location");
            if (code < 300 || code >= 400 || next == null) return c;
            URL target = new URL(u, next);
            // credentials for one site must not follow a redirect to another
            if (!target.getHost().equalsIgnoreCase(u.getHost())) {
                headers = new java.util.HashMap<>(headers);
                headers.remove("Cookie");
                headers.remove("Authorization");
            }
            u = target;
            c.disconnect();
        }
        throw new IOException("تحويلات كثيرة");
    }
}
