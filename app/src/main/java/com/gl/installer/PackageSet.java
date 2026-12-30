package com.gl.installer;

import java.io.IOException;
import java.util.*;
import java.util.regex.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class PackageSet {
    static final long MAX_BYTES = 8L * 1024 * 1024 * 1024;
    private static final Pattern ABI = Pattern.compile(
            "(?:^|[./_-])(arm64[_-]v8a|armeabi[_-]v7a|armeabi|x86[_-]64|x86|riscv64)(?=[./_-]|$)");

    final List<ZipEntry> apks;
    final long bytes;
    final boolean hasObb;

    private PackageSet(List<ZipEntry> apks, boolean hasObb) throws IOException {
        this.apks = apks;
        this.hasObb = hasObb;
        long total = 0;
        for (ZipEntry entry : apks) {
            if (entry.getSize() <= 0 || entry.getSize() > MAX_BYTES - total) {
                throw new IOException("Некорректный или слишком большой APK в комплекте.");
            }
            total += entry.getSize();
        }
        bytes = total;
    }

    static boolean supported(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".apk") || lower.endsWith(".apks") || lower.endsWith(".apkm")
                || lower.endsWith(".xapk") || lower.endsWith(".zip");
    }

    // Providers sometimes omit names or extensions; only recognized MIME types get fallbacks.
    static String nameFromMime(String name, String mime) {
        if (name != null && supported(name)) return name;
        if (mime == null) return null;
        if ("application/vnd.android.package-archive".equalsIgnoreCase(mime)
                || "application/x-apk".equalsIgnoreCase(mime)) return "application.apk";
        if ("application/zip".equalsIgnoreCase(mime)
                || "application/x-zip-compressed".equalsIgnoreCase(mime)
                || "application/x-apks".equalsIgnoreCase(mime)
                || "application/x-apkm".equalsIgnoreCase(mime)
                || "application/x-xapk".equalsIgnoreCase(mime)) return "application.zip";
        return null;
    }

    static boolean isApk(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(".apk");
    }

    static PackageSet read(ZipFile zip, String[] deviceAbis) throws IOException {
        if (zip.size() > 4096) throw new IOException("Слишком много файлов в комплекте.");
        List<ZipEntry> candidates = new ArrayList<>();
        Set<String> paths = new HashSet<>();
        boolean hasObb = false;
        boolean hasAssetSlices = false;
        for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements();) {
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) continue;
            String path = entry.getName().toLowerCase(Locale.ROOT);
            if (!paths.add(path)) throw new IOException("В комплекте есть повторяющиеся имена.");
            if (path.endsWith(".obb")) hasObb = true;
            if (!isApk(path)) continue;
            if (path.startsWith("asset-slices/")) hasAssetSlices = true;
            else candidates.add(entry);
        }
        if (candidates.isEmpty()) throw new IOException("В архиве нет установочных APK.");

        List<ZipEntry> universal = named(candidates, "universal.apk");
        if (universal.size() == 1) return new PackageSet(universal, hasObb);
        if (universal.size() > 1) throw ambiguous();
        if (hasAssetSlices) throw new IOException("Комплект требует отдельной доставки ресурсов Google Play.");
        if (candidates.size() == 1) {
            ZipEntry only = candidates.get(0);
            String name = basename(only);
            if (name.startsWith("split_") || name.startsWith("config.") ||
                    (only.getName().startsWith("splits/") && !name.equals("base-master.apk"))) {
                throw new IOException("В комплекте нет основного APK.");
            }
            if (abi(only) != null) selectAbi(candidates, deviceAbis);
            return new PackageSet(candidates, hasObb);
        }

        if (paths.contains("splits/base-master.apk")) {
            // A bundletool archive may include standalone alternatives alongside its split set.
            candidates.removeIf(entry -> entry.getName().toLowerCase(Locale.ROOT).startsWith("standalones/"));
        }

        List<ZipEntry> bases = named(candidates, "base.apk", "base-master.apk");
        if (bases.isEmpty()) {
            for (ZipEntry candidate : candidates) {
                if (!isSplitName(basename(candidate))) bases.add(candidate);
            }
        }
        if (bases.size() != 1) throw ambiguous();
        ZipEntry base = bases.get(0);
        boolean bundletool = base.getName().toLowerCase(Locale.ROOT).equals("splits/base-master.apk");
        for (ZipEntry candidate : candidates) {
            if (candidate == base) continue;
            String path = candidate.getName().toLowerCase(Locale.ROOT);
            String name = basename(candidate);
            if (bundletool) {
                if (!path.equals("splits/" + name) || !name.contains("-") ||
                        name.matches("base-master[-_].*")) throw ambiguous();
            } else if (!isSplitName(name)) {
                throw ambiguous();
            }
        }
        String abi = selectAbi(candidates, deviceAbis);
        List<ZipEntry> result = new ArrayList<>();
        result.add(base);
        for (ZipEntry candidate : candidates) {
            if (candidate == base) continue;
            String target = abi(candidate);
            if (target == null || target.equals(abi)) result.add(candidate);
        }
        return new PackageSet(result, hasObb);
    }

    private static boolean isSplitName(String name) {
        return name.startsWith("split_") || name.startsWith("split-") || name.startsWith("config.");
    }

    private static List<ZipEntry> named(List<ZipEntry> entries, String... names) {
        List<ZipEntry> matches = new ArrayList<>();
        for (ZipEntry entry : entries) {
            if (Arrays.asList(names).contains(basename(entry))) matches.add(entry);
        }
        return matches;
    }

    private static String basename(ZipEntry entry) {
        String name = entry.getName().toLowerCase(Locale.ROOT);
        return name.substring(name.lastIndexOf('/') + 1);
    }

    private static String abi(ZipEntry entry) {
        Matcher match = ABI.matcher(basename(entry));
        return match.find() ? match.group(1).replace('-', '_') : null;
    }

    private static String selectAbi(List<ZipEntry> entries, String[] deviceAbis) throws IOException {
        Set<String> available = new HashSet<>();
        for (ZipEntry entry : entries) {
            String target = abi(entry);
            if (target != null) available.add(target);
        }
        if (available.isEmpty()) return null;
        for (String deviceAbi : deviceAbis) {
            String normalized = deviceAbi.replace('-', '_');
            if (available.contains(normalized)) return normalized;
        }
        throw new IOException("В комплекте нет APK для архитектуры этого устройства.");
    }

    private static IOException ambiguous() {
        return new IOException("В архиве несколько вариантов APK или неизвестная структура комплекта.");
    }
}
