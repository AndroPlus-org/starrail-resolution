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
        if(pack.length()!=location.packSize || entry.length!=location.size) throw new IOException("资源包或配置长度不符");
        ProfileConfig config=new ProfileConfig(entry);
        String currentMd5=Hashing.md5(pack);
        if(currentMd5.equals(location.packMd5)) return new VerifiedProfile(config,currentMd5,entry,location);

        // Try to reconstruct the exact official entry for this manifest generation
        // so "restore official" continues to work after an incremental HPatch
        // hotfix carries over a previous resolution edit into a new pack.
        List<byte[]> normalizedCandidates=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        seen.add(Hashing.sha256(entry));

        if(backups!=null) {
            File saved=officialFile(backups,location);
            addNormalizedFromOfficial(config,readCandidateFile(saved),normalizedCandidates,seen);
            File fullBaseline=new File(backups,"baseline-"+location.packMd5+".bytes");
            if(fullBaseline.isFile() && fullBaseline.length()==location.packSize) {
                try {addNormalizedFromOfficial(config,ResourceTransaction.readEntry(fullBaseline,location),normalizedCandidates,seen);}
                catch(IOException ignored) { }
            }
            if(backups.isDirectory()) {
                File[] priorOriginals=backups.listFiles(file->file.isFile()
                    && file.getName().startsWith("official-entry-") && file.getName().endsWith(".bytes"));
                if(priorOriginals!=null) {
                    Arrays.sort(priorOriginals,Comparator.comparingLong(File::lastModified).reversed()
                        .thenComparing(File::getName,Comparator.reverseOrder()));
                    for(File file:priorOriginals) {
                        if(file.equals(saved)) continue;
                        addNormalizedFromOfficial(config,readCandidateFile(file),normalizedCandidates,seen);
                    }
                }
            }
        }
        try {addNormalizedCandidate(config.restoreKnownOfficialHighest(),normalizedCandidates,seen);}
        catch(IOException ignored) { }
        try {addNormalizedCandidate(config.legacyOriginalEntry(),normalizedCandidates,seen);}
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
        if(officialEntry==null) throw new IOException("当前资源包未认证官方基线，无法自动恢复官方档位；请使用撤销或游戏内资源修复");
        return officialEntry.clone();
    }

    public void retainOriginal(File backups) throws IOException {
        if(officialEntry==null) return;
        if(!backups.isDirectory() && !backups.mkdirs()) throw new IOException("无法创建原始配置备份目录");
        File destination=officialFile(backups,location);
        if(destination.exists()) {
            if(destination.length()!=officialEntry.length
                    || !Arrays.equals(Files.readAllBytes(destination.toPath()),officialEntry)) {
                throw new IOException("原始配置备份与当前官方资源不符，未写入游戏");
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
