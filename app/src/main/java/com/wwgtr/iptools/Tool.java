package com.wwgtr.iptools;

/** Each tool with the hints of its input fields (null means no field). */
enum Tool {
    INFO(R.drawable.ic_info, 0xFF22D3EE, "معلومات الشبكة", null, null),
    LAN(R.drawable.ic_lan, 0xFF34D399, "فحص أجهزة الشبكة المحلية", null, null),
    ADMIN(R.drawable.ic_router, 0xFFE879F9, "كاشف لوحات الإدارة", null, null),
    WIFI(R.drawable.ic_wifi, 0xFF60A5FA, "محلل الواي فاي", null, null),
    PING(R.drawable.ic_ping, 0xFFF472B6, "Ping مع رسم بياني", "المضيف أو IP", "عدد المحاولات (20)"),
    TRACE(R.drawable.ic_trace, 0xFFA78BFA, "تتبع المسار Traceroute", "المضيف أو IP", null),
    PORTS(R.drawable.ic_ports, 0xFFFB923C, "فاحص المنافذ", "المضيف أو IP", "المنافذ مثل 1-1024,8080 (فارغ = الشائعة)"),
    DNS(R.drawable.ic_dns, 0xFF2DD4BF, "استعلام DNS", "النطاق أو IP", "خادم DNS (اختياري)"),
    WHOIS(R.drawable.ic_whois, 0xFFFBBF24, "Whois", "النطاق أو IP", null),
    WEB(R.drawable.ic_web, 0xFF4ADE80, "ترويسات HTTP وشهادة SSL", "عنوان الموقع", null),
    CALC(R.drawable.ic_calc, 0xFF818CF8, "حاسبة الشبكات الفرعية", "عنوان IPv4", "البادئة أو القناع (24)"),
    CONVERT(R.drawable.ic_convert, 0xFF38BDF8, "محول عناوين IP", "IP أو رقم عشري أو 0x", null),
    BLACKLIST(R.drawable.ic_shield, 0xFFF87171, "فحص القوائم السوداء", "IP أو النطاق", null),
    WOL(R.drawable.ic_power, 0xFFFACC15, "إيقاظ عبر الشبكة WoL", "عنوان MAC", "عنوان البث (اختياري)"),
    ROUTER(R.drawable.ic_router, 0xFFC084FC, "صفحة إعدادات الراوتر", null, null);

    final int icon, color;
    final String title, hint, extra;

    Tool(int icon, int color, String title, String hint, String extra) {
        this.icon = icon;
        this.color = color;
        this.title = title;
        this.hint = hint;
        this.extra = extra;
    }
}
