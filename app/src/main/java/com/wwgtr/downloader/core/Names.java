package com.wwgtr.downloader.core;

import java.net.URLDecoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Names {
    private Names() {}

    /** A safe file name from the Content-Disposition header, or from the address. */
    public static String pick(String url, String disposition) {
        String name = "";
        Matcher m = Pattern.compile("(?i)filename\\*\\s*=\\s*UTF-8''([^;]+)").matcher(disposition);
        if (m.find()) name = decode(m.group(1));
        else {
            m = Pattern.compile("(?i)filename\\s*=\\s*\"?([^\";]+)").matcher(disposition);
            if (m.find()) name = m.group(1);
        }
        if (name.trim().isEmpty()) {
            String path = url.split("[?#]")[0];
            name = decode(path.substring(path.lastIndexOf('/') + 1));
        }
        return clean(name);
    }

    public static String clean(String name) {
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim().replaceAll("^\\.+", "");
        if (name.length() > 100) name = name.substring(name.length() - 100);
        return name.isEmpty() ? "download" : name;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    public static boolean hls(String url, String type) {
        return url.split("[?#]")[0].toLowerCase().endsWith(".m3u8") || type.toLowerCase().contains("mpegurl");
    }
}
