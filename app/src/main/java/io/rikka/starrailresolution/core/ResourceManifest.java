package io.rikka.starrailresolution.core;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Reads the version-4 DesignData index; no resource offsets are hard-coded. */
public final class ResourceManifest {
    public static final long DEVICE_CONFIG_HASH = 0x98a6ccac21eabbe7L;

    public static final class Entry {
        public final String packMd5;
        public final long packSize, offset;
        public final int size;
        public Entry(String md5, long packSize, long offset, int size) {
            this.packMd5 = md5; this.packSize = packSize; this.offset = offset; this.size = size;
        }
    }

    public static Entry locate(byte[] manifest) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(manifest));
        if (in.readInt() != 255 || in.readInt() != 4) throw new IOException(Text.t("不支持的资源清单格式","サポートされていないリソースマニフェスト形式です","Unsupported resource manifest format"));
        int packs = in.readInt(), total = in.readInt();
        if (packs < 1 || packs > 10000 || total < 1 || total > 5000000) throw new IOException(Text.t("资源清单计数异常","リソースマニフェストの件数が異常です","Abnormal resource manifest counts"));
        Entry found = null;
        long seen = 0;
        for (int pack = 0; pack < packs; pack++) {
            in.readLong();
            byte[] md5 = new byte[16]; in.readFully(md5);
            String md5String = Hashing.hex(md5);
            long packSize = in.readLong(); int count = in.readInt();
            if (packSize < 1 || count < 0 || count > total - seen) throw new IOException(Text.t("资源包信息异常","リソースパックの情報が異常です","Abnormal resource pack information"));
            for (int i = 0; i < count; i++) {
                long hash = in.readLong();
                long size = Integer.toUnsignedLong(in.readInt());
                long offset = Integer.toUnsignedLong(in.readInt());
                if (offset > packSize || size > packSize - offset) throw new IOException(Text.t("资源条目超出包边界","リソースエントリがパックの境界を超えています","Resource entry exceeds the pack boundary"));
                if (hash == DEVICE_CONFIG_HASH) {
                    if (found != null || size < 100 || size > 1000000) throw new IOException(Text.t("设备配置定位不唯一","デバイス設定の位置を一意に特定できません","Cannot uniquely locate the device configuration"));
                    found = new Entry(md5String, packSize, offset, (int) size);
                }
            }
            seen += count;
            int languageLength = in.readUnsignedShort();
            byte[] language = new byte[languageLength]; in.readFully(language);
            new String(language, StandardCharsets.UTF_8);
            if (in.readUnsignedByte() != 128) throw new IOException(Text.t("不支持的资源封装标志","サポートされていないリソースのパッケージフラグです","Unsupported resource packaging flag"));
        }
        if (seen != total || in.available() != 0 || found == null) throw new IOException(Text.t("资源清单不完整或未找到设备配置","リソースマニフェストが不完全か、デバイス設定が見つかりません","Resource manifest is incomplete or the device configuration was not found"));
        return found;
    }

    private ResourceManifest() {}
}
