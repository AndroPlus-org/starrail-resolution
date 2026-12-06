package io.rikka.starrailresolution.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Authenticates a resource generation and retains its own original resolution table. */
public final class VerifiedProfile {
    public final ProfileConfig config;
    public final String currentMd5;
    private final byte[] officialEntry;
    private final ResourceManifest.Entry location;

    private VerifiedProfile(ProfileConfig config,String currentMd5,byte[] official,ResourceManifest.Entry location) {
        this.config=config;this.currentMd5=currentMd5;
        this.officialEntry=official==null?null:official.clone();
        this.location=location;
    }

    public boolean hasOfficialBaseline() {return officialEntry!=null;}

    public static VerifiedProfile inspect(File pack,ResourceManifest.Entry location,byte[] entry,File backups) throws IOException {
        if(pack.length()!=location.packSize || entry.length!=location.size) throw new IOException(Text.t("资源包或配置长度不符","リソースパックまたは設定の長さが一致しません","Resource pack or configuration length does not match"));
        ProfileConfig config=new ProfileConfig(entry);
        String currentMd5=Hashing.md5(pack);
        if(currentMd5.equals(location.packMd5)) return new VerifiedProfile(config,currentMd5,entry,location);

        // An incremental hotfix can carry earlier edits into a new pack.
        // Authenticate any reconstructed official entry against the new manifest.
        List<byte[]> normalizedCandidates=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        seen.add(Hashing.sha256(entry));

        // Decode the optional frame-rate edit separately from resolution changes.
        // The same manifest check below authenticates every reconstruction, even
        // when a hotfix has moved the entry or no local backup predates the edit.
        byte[] withoutMenu=null;
        try {withoutMenu=FrameRateMenu.baselineCandidate(config);}
        catch(IOException unsupportedFpsLayout) { /* Resolution-only editing remains available. */ }
        ProfileConfig normalizedConfig=withoutMenu==null?config:new ProfileConfig(withoutMenu);
        addNormalizedCandidate(withoutMenu,normalizedCandidates,seen);

        if(backups!=null) {
            File saved=officialFile(backups,location);
            byte[] savedEntry=readCandidateFile(saved);
            // Native flags may already have existed and changed without any
            // layout compaction. The saved entry from this generation is also
            // a candidate; its filename alone never proves it is authentic.
            if(savedEntry!=null && savedEntry.length==location.size) addNormalizedCandidate(savedEntry,normalizedCandidates,seen);
            addNormalizedFromOfficial(normalizedConfig,savedEntry,normalizedCandidates,seen);
            File fullBaseline=new File(backups,"baseline-"+location.packMd5+".bytes");
            if(fullBaseline.isFile() && fullBaseline.length()==location.packSize) {
                try {addNormalizedFromOfficial(normalizedConfig,ResourceTransaction.readEntry(fullBaseline,location),normalizedCandidates,seen);}
                catch(IOException ignored) { }
            }
            File[] priorOriginals=originalFiles(backups);
            for(int i=priorOriginals.length-1;i>=0;i--) {
                File file=priorOriginals[i];
                if(file.equals(saved)) continue;
                addNormalizedFromOfficial(normalizedConfig,readCandidateFile(file),normalizedCandidates,seen);
            }
        }
        try {addNormalizedCandidate(normalizedConfig.restoreKnownOfficialHighest(),normalizedCandidates,seen);}
        catch(IOException ignored) { }
        try {addNormalizedCandidate(normalizedConfig.legacyOriginalEntry(),normalizedCandidates,seen);}
        catch(IOException ignored) { }

        for(byte[] normalized:normalizedCandidates) {
            if(Hashing.substitutedMd5(pack,location.offset,normalized).equals(location.packMd5)) {
                return new VerifiedProfile(config,currentMd5,normalized,location);
            }
        }

        // The entry itself decoded cleanly under the strict binary schema at the
        // manifest-resolved offset/length, even though the full pack MD5 differs
        // (e.g. a hotfix carried over edits or backups were cleared). Allow editing
        // and undo, while marking the official baseline as unverified.
        return new VerifiedProfile(config,currentMd5,null,location);
    }

    private static byte[] readCandidateFile(File file) {
        if(file==null || !file.isFile()) return null;
        long length=file.length();
        if(length<100 || length>1000000) return null;
        try {return Files.readAllBytes(file.toPath());}
        catch(IOException ignored) {return null;}
    }

    public static ProfileConfig oldestSavedOriginal(File backups) {
        for(File file:originalFiles(backups)) {
            byte[] entry=readCandidateFile(file);
            if(entry==null) continue;
            try { return new ProfileConfig(entry); }
            catch(IOException ignored) { }
        }
        return null;
    }

    private static File[] originalFiles(File backups) {
        File[] files=backups.listFiles(file->file.isFile()
            && file.getName().startsWith("official-entry-") && file.getName().endsWith(".bytes"));
        if(files==null) return new File[0];
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        return files;
    }

    private static void addNormalizedFromOfficial(ProfileConfig current,byte[] officialBytes,List<byte[]> out,Set<String> seen) {
        if(officialBytes==null) return;
        try {addNormalizedCandidate(current.restoreResolutions(new ProfileConfig(officialBytes)),out,seen);}
        catch(IOException ignored) { }
    }

    private static void addNormalizedCandidate(byte[] normalized,List<byte[]> out,Set<String> seen) {
        if(normalized==null) return;
        if(seen.add(Hashing.sha256(normalized))) out.add(normalized);
    }

    public byte[] originalEntry() throws IOException {
        if(officialEntry==null) throw new IOException(Text.t("当前资源包未认证官方基线，无法自动恢复官方档位；请使用撤销或游戏内资源修复","現在のリソースパックは公式ベースラインとして認証されていないため、公式の段階を自動復元できません。取り消しまたはゲーム内のリソース修復を使用してください","The current resource pack is not an authenticated official baseline, so official grades cannot be restored automatically. Use undo or the in-game resource repair"));
        return officialEntry.clone();
    }

    public void retainOriginal(File backups) throws IOException {
        if(officialEntry==null) return;
        if(!backups.isDirectory() && !backups.mkdirs()) throw new IOException(Text.t("无法创建原始配置备份目录","元の設定のバックアップ用ディレクトリを作成できません","Cannot create the original configuration backup directory"));
        File destination=officialFile(backups,location);
        if(destination.exists()) {
            if(destination.length()!=officialEntry.length
                    || !Arrays.equals(Files.readAllBytes(destination.toPath()),officialEntry)) {
                throw new IOException(Text.t("原始配置备份与当前官方资源不符，未写入游戏","元の設定のバックアップが現在の公式リソースと一致しないため、ゲームに書き込みませんでした","The original configuration backup does not match the current official resources; nothing was written to the game"));
            }
            return;
        }
        // Persist the authenticated original before any game write. A killed
        // process can then identify/restore a patched newer release without
        // relying on an old release's hard-coded dimensions or fingerprint.
        File temporary=File.createTempFile(".official-entry-",".tmp",backups);
        try {
            ResourceTransaction.writeSynced(temporary,officialEntry);
            Files.move(temporary.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE);
        } finally {Files.deleteIfExists(temporary.toPath());}
    }

    private static File officialFile(File backups,ResourceManifest.Entry location) {
        return new File(backups,"official-entry-"+location.packMd5+".bytes");
    }
}
