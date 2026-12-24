package com.wwgtr.iptools;

/** Each tool with the hints of its input fields (null means no field). */
enum Tool {
    INFO("معلومات الشبكة", null, null),
    LAN("فحص أجهزة الشبكة المحلية", null, null),
    WIFI("محلل الواي فاي", null, null),
    PING("Ping مع رسم بياني", "المضيف أو IP", "عدد المحاولات (20)"),
    TRACE("تتبع المسار Traceroute", "المضيف أو IP", null),
    PORTS("فاحص المنافذ", "المضيف أو IP", "المنافذ مثل 1-1024,8080 (فارغ = الشائعة)"),
    DNS("استعلام DNS", "النطاق أو IP", "خادم DNS (اختياري)"),
    WHOIS("Whois", "النطاق أو IP", null),
    WEB("ترويسات HTTP وشهادة SSL", "عنوان الموقع", null),
    CALC("حاسبة الشبكات الفرعية", "عنوان IPv4", "البادئة أو القناع (24)"),
    CONVERT("محول عناوين IP", "IP أو رقم عشري أو 0x", null),
    BLACKLIST("فحص القوائم السوداء", "IP أو النطاق", null),
    WOL("إيقاظ عبر الشبكة WoL", "عنوان MAC", "عنوان البث (اختياري)"),
    ROUTER("صفحة إعدادات الراوتر", null, null);

    final String title, hint, extra;

    Tool(String title, String hint, String extra) {
        this.title = title;
        this.hint = hint;
        this.extra = extra;
    }
}
