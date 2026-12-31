package io.github.n0rthisle.applepods.utils;

import android.os.Build;
import android.os.Process;

/** Runs in a dedicated app_process. Only this process needs access to /dev/uhid. */
public final class HeadTrackerRootCommand {
    private static native int run(String address);

    public static void main(String[] args) {
        if (Process.myUid() != 0 || args.length != 1) throw new IllegalArgumentException();
        String[] abis = Process.is64Bit() ? Build.SUPPORTED_64_BIT_ABIS : Build.SUPPORTED_32_BIT_ABIS;
        System.load(System.getenv("CLASSPATH") + "!/lib/" + abis[0] + "/libapplepods_headtracker.so");
        boolean probe = "--probe".equals(args[0]);
        int status = run(probe ? null : args[0]);
        if (probe) System.out.println("uhid=" + (status == 0));
        System.exit(status);
    }
}
