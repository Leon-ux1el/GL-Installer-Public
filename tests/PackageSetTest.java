package com.gl.installer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class PackageSetTest {
    private static final String[] DEVICE = {"arm64-v8a", "armeabi-v7a"};

    public static void main(String[] args) throws Exception {
        check(read(DEVICE, "universal.apk", "splits/base-master.apk").apks.size() == 1);
        check(names(read(DEVICE, "base.apk", "split_config.arm64_v8a.apk", "split_config.armeabi_v7a.apk",
                "split_config.ru.apk")).equals(Arrays.asList("base.apk", "split_config.arm64_v8a.apk", "split_config.ru.apk")));
        check(names(read(DEVICE, "com.example.apk", "config.armeabi_v7a.apk", "config.x86.apk",
                "Android/obb/com.example/main.1.com.example.obb")).equals(
                Arrays.asList("com.example.apk", "config.armeabi_v7a.apk")));
        check(read(DEVICE, "com.example.apk", "Android/obb/com.example/main.1.com.example.obb").hasObb);
        check(names(read(DEVICE, "splits/base-master.apk", "splits/base-arm64_v8a.apk",
                "splits/feature-master.apk", "standalones/standalone-arm64_v8a.apk"))
                .equals(Arrays.asList("splits/base-master.apk", "splits/base-arm64_v8a.apk", "splits/feature-master.apk")));
        check(names(read(DEVICE, "base.apk", "split_001_split_config.arm64_v8a.apk", "GL_BACKUP.properties"))
                .equals(Arrays.asList("base.apk", "split_001_split_config.arm64_v8a.apk")));
        check(names(read(new String[]{"x86_64", "x86"}, "base.apk", "split_config.x86_64.apk", "split_config.x86.apk"))
                .equals(Arrays.asList("base.apk", "split_config.x86_64.apk")));
        check(read(DEVICE, "base.apk", "split_config.ru.apk").bytes == 6);
        check("hello.apk".equals(PackageSet.nameFromMime("hello.apk", "application/octet-stream")));
        check("app.apk".equals(PackageSet.nameFromMime("app.apk", null)));
        check("application.apk".equals(PackageSet.nameFromMime(null, "application/vnd.android.package-archive")));
        check("application.apk".equals(PackageSet.nameFromMime(null, "application/x-apk")));
        check("application.zip".equals(PackageSet.nameFromMime("unknown", "application/zip")));
        check("application.zip".equals(PackageSet.nameFromMime(null, "application/x-zip-compressed")));
        check("application.zip".equals(PackageSet.nameFromMime(null, "application/x-apks")));
        check("application.zip".equals(PackageSet.nameFromMime(null, "application/x-apkm")));
        check("application.zip".equals(PackageSet.nameFromMime(null, "application/x-xapk")));
        check(PackageSet.nameFromMime("config.bin", "application/octet-stream") == null);
        check(PackageSet.nameFromMime("readme.pdf", "application/pdf") == null);
        rejects("base.apk", "split_config.x86.apk");
        rejects("base.apk", "other.apk");
        rejects("splits/base-master.apk", "splits/base-master_2.apk");
        rejects("standalones/standalone-arm64_v8a.apk", "standalones/standalone-x86.apk");
        rejects("split_config.en.apk");
        rejects("splits/base-master.apk", "asset-slices/texture-master.apk");
        rejects("base.apk", "BASE.APK");
        rejects("readme.txt");
        System.out.println("PASS: 27 package-set/file-type checks");
    }

    private static List<String> names(PackageSet set) {
        List<String> names = new ArrayList<>();
        for (ZipEntry apk : set.apks) names.add(apk.getName());
        return names;
    }

    private static PackageSet read(String[] abis, String... names) throws IOException {
        Path path = Files.createTempFile("installer-test-", ".zip");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
                for (String name : names) {
                    zip.putNextEntry(new ZipEntry(name));
                    zip.write(new byte[]{1, 2, 3});
                    zip.closeEntry();
                }
            }
            try (ZipFile zip = new ZipFile(path.toFile())) {
                return PackageSet.read(zip, abis);
            }
        } finally {
            Files.deleteIfExists(path);
        }
    }

    private static void rejects(String... names) throws IOException {
        try {
            read(DEVICE, names);
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("Unexpectedly accepted " + Arrays.toString(names));
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
