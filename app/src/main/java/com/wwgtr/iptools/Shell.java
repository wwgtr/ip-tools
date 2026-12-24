package com.wwgtr.iptools;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/** Connection to the Shizuku user service. */
final class Shell {
    private Shell() {}

    private static volatile IShell service;
    private static volatile CountDownLatch latch = new CountDownLatch(1);

    private static final ServiceConnection CONNECTION = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (binder != null && binder.pingBinder()) service = IShell.Stub.asInterface(binder);
            latch.countDown();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            service = null;
            latch = new CountDownLatch(1);
        }
    };

    static boolean running() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11();
        } catch (Throwable e) {
            return false;
        }
    }

    static boolean granted() {
        return running() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
    }

    /** Must be called off the main thread. */
    static String run(Context c, String... command) throws Exception {
        if (!running()) throw new IllegalStateException("خدمة Shizuku غير مشغلة. افتح أداة «إعداد Shizuku».");
        if (!granted()) throw new IllegalStateException("لم تمنح الإذن. افتح أداة «إعداد Shizuku».");
        if (service == null) {
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                    new ComponentName(c.getPackageName(), ShellService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("shell")
                    .version(BuildConfig.VERSION_CODE);
            Shizuku.bindUserService(args, CONNECTION);
            latch.await(10, TimeUnit.SECONDS);
        }
        IShell s = service;
        if (s == null) throw new IllegalStateException("تعذر الاتصال بخدمة Shizuku. أعد تشغيلها.");
        return s.run(command);
    }
}
