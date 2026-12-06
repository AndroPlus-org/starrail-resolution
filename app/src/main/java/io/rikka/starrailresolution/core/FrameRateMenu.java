package io.rikka.starrailresolution.core;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Controls which frame rates the game offers. The player's chosen FPS lives elsewhere. */
public final class FrameRateMenu {
    /** Internal GPU name used when the device does not report one; translated only for display. */
    public static final String UNKNOWN_GPU="未知 GPU";
    private static final String FLAG="Support120FPS";
    private final ProfileConfig source;
    private final List<String> targets;

    FrameRateMenu(ProfileConfig source,String gpu) {
        this.source=source;
        List<String> matched=new ArrayList<>(),fallback=new ArrayList<>();
        for(String name:source.deviceSettings().keySet()) {
            boolean hasGpuRule=false,matches=true;
            for(Map<String,Object> rule:rules(source,name)) {
                if(!"GraphicsDeviceName".equals(rule.get("Info"))) continue;
                hasGpuRule=true;
                matches &= matchesGpu(values(rule),gpu);
            }
            // Overlapping GPU profiles are real (e.g. both Adreno 830 tiers).
            // Where there is no matching GPU rule the game uses its default
            // and hardware-score profiles; those must agree on the menu flag.
            if(!hasGpuRule) fallback.add(name);
            else if(matches) matched.add(name);
        }
        // Without a GPU name any row can be selected at runtime. Cover every
        // candidate rather than assuming the fallback profile wins.
        if(gpu==null || gpu.isEmpty() || UNKNOWN_GPU.equals(gpu))
            targets=Collections.unmodifiableList(new ArrayList<>(source.deviceSettings().keySet()));
        else targets=Collections.unmodifiableList(matched.isEmpty()?fallback:matched);
    }

    public List<String> profiles() {return targets;}
    public boolean anyEnabled() {
        return targets.stream().anyMatch(n->Boolean.TRUE.equals(device(source,n).get(FLAG)));
    }
    public boolean enabled() {
        return !targets.isEmpty() && targets.stream().allMatch(n->Boolean.TRUE.equals(device(source,n).get(FLAG)));
    }

    public byte[] change(boolean enable) throws IOException {
        if(targets.isEmpty()) throw new IOException(Text.t("未找到适用的帧率配置","適用できるフレームレート設定が見つかりません","No applicable frame rate configuration found"));
        boolean matches=targets.stream().allMatch(n->Boolean.TRUE.equals(device(source,n).get(FLAG))==enable);
        if(matches) return source.originalBytes();
        ProfileConfig edited=copyForEditing(source);
        if(!enable && removeAddedFlags(edited,targets)) return checked(edited,targets,false);
        // Explicit false values already have a slot. Missing values only cost
        // space on enable. On disable a native slot can be switched off in place.
        for(String name:targets) {
            Map<String,Object> row=device(edited,name);
            if(enable || row.containsKey(FLAG)) row.put(FLAG,enable);
        }
        int growth=edited.encode().length-source.originalBytes().length;
        if(growth>0 && !GpuRuleSpace.compact(gpuLists(edited),growth))
            throw new IOException(Text.t("此资源没有足够的定长空间写入 120 帧选项","このリソースには 120 FPS オプションを書き込む固定長の空き領域が足りません","This resource lacks fixed-length space to write the 120 FPS option"));
        return checked(edited,targets,enable);
    }

    // Offer verification a candidate with the recognized layout edit reversed.
    // Only a full pack hash match may authenticate this candidate as official.
    static byte[] baselineCandidate(ProfileConfig source) throws IOException {
        List<String> flags=new ArrayList<>();
        for(String name:source.deviceSettings().keySet())
            if(Boolean.TRUE.equals(device(source,name).get(FLAG))) flags.add(name);
        if(flags.isEmpty()) return null;
        ProfileConfig edited=copyForEditing(source);
        return removeAddedFlags(edited,flags)?checked(edited,flags,false):null;
    }

    private static boolean removeAddedFlags(ProfileConfig edited,List<String> flags) throws IOException {
        if(!flags.stream().allMatch(n->Boolean.TRUE.equals(device(edited,n).get(FLAG)))) return false;
        for(String name:flags) device(edited,name).remove(FLAG);
        int missing=edited.originalBytes().length-edited.encode().length;
        if(GpuRuleSpace.expand(gpuLists(edited),missing)) return true;
        for(String name:flags) device(edited,name).put(FLAG,true);
        return false;
    }

    private static ProfileConfig copyForEditing(ProfileConfig source) throws IOException {
        // A schema decoder may accept noncanonical integer encodings. Never
        // silently canonicalize unrelated bytes to make room for this edit.
        byte[] original=source.originalBytes();
        if(!Arrays.equals(source.encode(),original)) throw new IOException(Text.t("此资源的编码无法逐字节复现","このリソースのエンコードをバイト単位で再現できません","This resource's encoding cannot be reproduced byte for byte"));
        return new ProfileConfig(original);
    }

    private static byte[] checked(ProfileConfig edited,List<String> targets,boolean enable) throws IOException {
        byte[] bytes=edited.encode();
        if(bytes.length!=edited.originalBytes().length) throw new IOException(Text.t("帧率配置长度校验失败","フレームレート設定の長さ検証に失敗しました","Frame rate configuration length check failed"));
        ProfileConfig reread=new ProfileConfig(bytes);
        if(!targets.stream().allMatch(n->Boolean.TRUE.equals(device(reread,n).get(FLAG))==enable))
            throw new IOException(Text.t("帧率配置回读校验失败","フレームレート設定の読み戻し検証に失敗しました","Frame rate configuration read-back check failed"));
        return bytes;
    }

    private static boolean matchesGpu(List<String> patterns,String gpu) {
        if(gpu==null) return false;
        for(String regex:patterns) {
            try {if(Pattern.compile(regex).matcher(gpu).find()) return true;}
            catch(PatternSyntaxException ignored) { /* The game may use a different regex dialect. */ }
        }
        return false;
    }

    private static List<List<String>> gpuLists(ProfileConfig config) {
        List<List<String>> lists=new ArrayList<>();
        for(String name:config.deviceSettings().keySet())
            for(Map<String,Object> rule:rules(config,name))
                if("GraphicsDeviceName".equals(rule.get("Info"))) lists.add(values(rule));
        return lists;
    }

    @SuppressWarnings("unchecked")
    private static Map<String,Object> device(ProfileConfig config,String name) {
        return (Map<String,Object>)config.deviceSettings().get(name);
    }
    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> rules(ProfileConfig config,String name) {
        return (List<Map<String,Object>>)device(config,name).getOrDefault("requirements",Collections.emptyList());
    }
    @SuppressWarnings("unchecked")
    private static List<String> values(Map<String,Object> rule) {
        return (List<String>)rule.getOrDefault("Values",Collections.emptyList());
    }
}
