package com.wwgtr.iptools;

/** Each tool with the hints of its input fields (null means no field). */
enum Tool {
    INFO("", "info", 0x22D3EE, "معلومات الشبكة", null, null),

    NMAP("الفحص المتقدم", "ports", 0x4ADE80, "Nmap الكامل", "الهدف: IP أو 192.168.1.0/24 أو نطاق", "خيارات Nmap مثل -sV -p 1-1000"),
    DEEP("الفحص المتقدم", "shield", 0xF87171, "فحص الأجهزة العميق", "فارغ = كل الشبكة، أو IP جهاز", null),
    CENSOR("الفحص المتقدم", "web", 0xFBBF24, "كشف الحجب والتلاعب", "الموقع مثل example.com", null),
    LINE("الفحص المتقدم", "ping", 0x34D399, "مراقب الخط المستمر", null, null),
    LAG("الفحص المتقدم", "trace", 0xF472B6, "تشخيص التقطيع", "الخادم (فارغ = 1.1.1.1)", null),
    TLSAUDIT("الفحص المتقدم", "shield", 0x60A5FA, "تدقيق أمان SSL", "الموقع أو موقع:منفذ", null),

    CHECKUP("الفحص والأداء", "shield", 0x34D399, "الفحص الشامل", null, null),
    SPEED("الفحص والأداء", "ping", 0xF472B6, "اختبار السرعة", null, null),
    PING("الفحص والأداء", "ping", 0xFB7185, "Ping مع رسم بياني", "المضيف أو IP", "عدد المحاولات (20)"),
    TRACE("الفحص والأداء", "trace", 0xA78BFA, "تتبع المسار", "المضيف أو IP", null),
    MTU("الفحص والأداء", "convert", 0x38BDF8, "قياس MTU", "المضيف (1.1.1.1)", null),
    DNSBENCH("الفحص والأداء", "dns", 0x2DD4BF, "أسرع خادم DNS", null, null),

    WIFI("الواي فاي والشبكات", "wifi", 0x60A5FA, "محلل الشبكات والمخفية", null, null),
    SIGNAL("الواي فاي والشبكات", "wifi", 0x4ADE80, "مقياس الإشارة", null, null),
    HISTORY("الواي فاي والشبكات", "calc", 0xFBBF24, "سجل الشبكات", null, null),
    QR("الواي فاي والشبكات", "ports", 0xC084FC, "مشاركة الشبكة QR", "اسم الشبكة", "كلمة المرور"),
    MOBILE("الواي فاي والشبكات", "router", 0x22D3EE, "شبكة الموبايل", null, null),
    USAGE("الواي فاي والشبكات", "convert", 0xFB923C, "استهلاك البيانات", null, null),

    LAN("أجهزة الشبكة", "lan", 0x34D399, "الأجهزة المتصلة", null, null),
    ADMIN("أجهزة الشبكة", "router", 0xE879F9, "كاشف لوحات الإدارة", null, null),
    DISCOVER("أجهزة الشبكة", "whois", 0x818CF8, "اكتشاف الخدمات", null, null),
    UPNP("أجهزة الشبكة", "power", 0xF87171, "منافذ UPnP بالراوتر", null, null),
    ROUTER("أجهزة الشبكة", "router", 0xC084FC, "صفحة الراوتر", null, null),
    WOL("أجهزة الشبكة", "power", 0xFACC15, "إيقاظ عبر الشبكة", "عنوان MAC", "عنوان البث (اختياري)"),

    PORTS("المواقع والأمان", "ports", 0xFB923C, "فاحص المنافذ", "المضيف أو IP", "مثل 1-1024,8080 (فارغ = الشائعة)"),
    DNS("المواقع والأمان", "dns", 0x2DD4BF, "استعلام DNS", "النطاق أو IP", "خادم DNS (اختياري)"),
    WHOIS("المواقع والأمان", "whois", 0xFBBF24, "Whois", "النطاق أو IP", null),
    WEB("المواقع والأمان", "web", 0x4ADE80, "HTTP وشهادة SSL", "عنوان الموقع", null),
    EXPIRY("المواقع والأمان", "calc", 0xF472B6, "انتهاء النطاق والشهادة", "النطاق", null),
    MAIL("المواقع والأمان", "web", 0x818CF8, "حماية البريد SPF", "النطاق", null),
    MONITOR("المواقع والأمان", "ping", 0x38BDF8, "مراقب المواقع", "النطاق", null),
    BLACKLIST("المواقع والأمان", "shield", 0xF87171, "القوائم السوداء", "IP أو النطاق", null),
    LEAK("المواقع والأمان", "shield", 0xA78BFA, "فحص تسرب VPN", null, null),

    CALC("حاسبات", "calc", 0x818CF8, "الشبكات الفرعية", "عنوان IPv4", "البادئة أو القناع (24)"),
    CONVERT("حاسبات", "convert", 0x38BDF8, "محول IP", "IP أو رقم عشري أو 0x", null),

    SHIZUKU("متقدم (Shizuku)", "power", 0x22D3EE, "إعداد Shizuku", null, null),
    SAVED("متقدم (Shizuku)", "wifi", 0x34D399, "الشبكات المحفوظة", "رقم الشبكة للحذف", null),
    CONNS("متقدم (Shizuku)", "trace", 0xF472B6, "اتصالات التطبيقات", null, null),
    FIREWALL("متقدم (Shizuku)", "shield", 0xF87171, "حجب إنترنت التطبيقات", null, null),
    CONTROL("متقدم (Shizuku)", "router", 0xFB923C, "التحكم بالشبكة وDNS", null, null),
    SYSTEM("متقدم (Shizuku)", "info", 0x818CF8, "تشخيص النظام", null, null);

    final String group, iconName, title, hint, extra;
    final int color;

    Tool(String group, String iconName, int rgb, String title, String hint, String extra) {
        this.group = group;
        this.iconName = iconName;
        this.color = 0xFF000000 | rgb;
        this.title = title;
        this.hint = hint;
        this.extra = extra;
    }

    int icon() {
        switch (iconName) {
            case "lan": return R.drawable.ic_lan;
            case "wifi": return R.drawable.ic_wifi;
            case "ping": return R.drawable.ic_ping;
            case "trace": return R.drawable.ic_trace;
            case "ports": return R.drawable.ic_ports;
            case "dns": return R.drawable.ic_dns;
            case "whois": return R.drawable.ic_whois;
            case "web": return R.drawable.ic_web;
            case "calc": return R.drawable.ic_calc;
            case "convert": return R.drawable.ic_convert;
            case "shield": return R.drawable.ic_shield;
            case "power": return R.drawable.ic_power;
            case "router": return R.drawable.ic_router;
            default: return R.drawable.ic_info;
        }
    }
}
