package com.wwgtr.iptools;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import com.wwgtr.iptools.core.Out;
import com.wwgtr.iptools.core.Tools;

import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;

/** Details of the active network. */
final class NetInfo {
    String type = "غير متصل", localIp, gateway, iface;
    int prefix = 24;
    final StringBuilder dns = new StringBuilder();
    final StringBuilder ipv6 = new StringBuilder();
    String firstDns = "1.1.1.1";

    static NetInfo read(Context c) {
        NetInfo n = new NetInfo();
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        Network net = cm.getActiveNetwork();
        if (net == null) return n;
        NetworkCapabilities caps = cm.getNetworkCapabilities(net);
        if (caps != null) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) n.type = "VPN";
            else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) n.type = "Wi-Fi";
            else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) n.type = "بيانات الهاتف";
            else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) n.type = "إيثرنت";
            else n.type = "متصل";
        }
        LinkProperties lp = cm.getLinkProperties(net);
        if (lp == null) return n;
        n.iface = lp.getInterfaceName();
        for (LinkAddress a : lp.getLinkAddresses()) {
            if (a.getAddress() instanceof Inet4Address) {
                n.localIp = a.getAddress().getHostAddress();
                n.prefix = a.getPrefixLength();
            } else n.ipv6.append("\n  ").append(a.getAddress().getHostAddress());
        }
        for (RouteInfo r : lp.getRoutes())
            if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address)
                n.gateway = r.getGateway().getHostAddress();
        for (InetAddress d : lp.getDnsServers()) {
            if (n.dns.length() == 0) n.firstDns = d.getHostAddress();
            n.dns.append("\n  ").append(d.getHostAddress());
        }
        return n;
    }

    @SuppressWarnings("deprecation")
    static void print(Context c, Out out) {
        NetInfo n = read(c);
        out.line("نوع الاتصال: " + n.type);
        if (n.iface != null) out.line("الواجهة: " + n.iface);
        if (n.localIp != null) out.line("IP المحلي: " + n.localIp + "/" + n.prefix);
        if (n.gateway != null) out.line("البوابة: " + n.gateway);
        if (n.dns.length() > 0) out.line("خوادم DNS:" + n.dns);
        if (n.ipv6.length() > 0) out.line("عناوين IPv6:" + n.ipv6);
        if (n.type.equals("Wi-Fi")) {
            WifiInfo w = c.getApplicationContext().getSystemService(WifiManager.class).getConnectionInfo();
            out.line("\nاسم الشبكة: " + w.getSSID());
            out.line("BSSID: " + w.getBSSID());
            out.line("قوة الإشارة: " + w.getRssi() + " dBm");
            out.line("سرعة الربط: " + w.getLinkSpeed() + " Mbps");
            out.line("التردد: " + w.getFrequency() + " MHz");
        }
        try {
            JSONObject j = new JSONObject(Tools.httpGet("https://ipwho.is/"));
            out.line("\nIP العام: " + j.optString("ip"));
            out.line("الدولة: " + j.optString("country"));
            out.line("المدينة: " + j.optString("city"));
            JSONObject con = j.optJSONObject("connection");
            if (con != null) {
                out.line("مزود الخدمة: " + con.optString("isp"));
                out.line("ASN: " + con.optString("asn"));
            }
        } catch (Exception e) {
            out.line("\nتعذر جلب IP العام: " + e.getMessage());
        }
    }
}
