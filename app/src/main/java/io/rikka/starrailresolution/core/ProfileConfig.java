package io.rikka.starrailresolution.core;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Schema decoder and length-preserving editor; pack authenticity is checked separately. */
public final class ProfileConfig {
    public static final String OFFICIAL_SHA256 = "c9fa969e1949dcbec7801f0f48e6dfa35c142fdab25db8a53bdfaf387a7abc9e";
    private static final String LEGACY_PROFILE = "Adreno VeryHigh";
    private static final int[][] ORIGINAL = {{1080,540},{1280,640},{1440,720},{1680,840},{2160,1080}};
    private final byte[] bytes;
    private final Map<String, Span> spans = new HashMap<>();
    private final Map<String, ResolutionTable> tables = new LinkedHashMap<>();
    private final Map<String, Object> devices;
    private final Map<String, Object> root;
    private int position;

    private static final class Span {
        final int offset, size, value;
        Span(int offset, int size, int value) { this.offset=offset; this.size=size; this.value=value; }
    }

    /** An explicitly serialized table; profiles without one inherit the default. */
    public static final class ResolutionTable {
        public final String name;
        private final List<ResolutionSpec> entries;
        private ResolutionTable(String name,List<ResolutionSpec> entries) {
            this.name=name;this.entries=Collections.unmodifiableList(new ArrayList<>(entries));
        }
        public int size() {return entries.size();}
        public ResolutionSpec get(int index) {return entries.get(index);}
        public ResolutionSpec highest() {return entries.get(entries.size()-1);}
    }

    private static final Map<String,String[]> SCHEMAS = new HashMap<>();
    static {
        SCHEMAS.put("Resolution", new String[]{"width:int","height:int"});
        SCHEMAS.put("Requirements", new String[]{"Info:str","Values:[]str"});
        SCHEMAS.put("Device", new String[]{"requirements:[]Requirements","renderResolutions:[]Resolution",
            "defaultVolatileGrade:int","Support120FPS:bool","enterBattleSwitchHLODAdvScene:bool",
            "PersistentLayerHighestLodLevel:int","DynamicLoadBattleArea:bool","DynamicUnloadBattleArea:bool",
            "EnableStoryStreamingSource:bool","TextureStreamingMemoryBudget:int","SupportMetalFX:bool"});
        SCHEMAS.put("Model", new String[]{"DeviceModel:str","ApiLevel:int"});
        SCHEMAS.put("Graphic", new String[]{"GraphicDeviceName:str","ApiLevel:int"});
        SCHEMAS.put("CpuGpu", new String[]{"GraphicDeviceName:str","DeviceModel:str","GraphicsDeviceType:int","DisableType:int"});
        SCHEMAS.put("ForceGles", new String[]{"DeviceModelList:[]Model","GraphicDeviceList:[]Graphic"});
        SCHEMAS.put("ForceVulkan", new String[]{"ForceGlesDeviceModelList:[]Model","DeviceModelList:[]Model","GraphicDeviceList:[]Graphic"});
        SCHEMAS.put("TempFix", new String[]{"TempFixDeviceModelList:[]CpuGpu"});
        SCHEMAS.put("Root", new String[]{"deviceSettings:{}Device","forceGlesDevices:ForceGles",
            "forceVulkanDevices:ForceVulkan","tempFixDevice:TempFix","ForceGraphicsJob:int","BackbufferColorSpace:int"});
    }

    @SuppressWarnings("unchecked")
    public ProfileConfig(byte[] input) throws IOException {
        if (input.length < 100 || input.length > 1000000) throw new IOException(Text.t("设备配置大小异常","デバイス設定のサイズが異常です","Abnormal device configuration size"));
        bytes = input.clone();
        root=(Map<String,Object>)read("Root", "", 0);
        if (position != bytes.length) throw new IOException(Text.t("设备配置尾部存在未识别数据","デバイス設定の末尾に認識できないデータがあります","Unrecognized data at the end of the device configuration"));
        devices=(Map<String,Object>)root.get("deviceSettings");
        if(devices==null) throw new IOException(Text.t("设备配置缺少 deviceSettings","デバイス設定に deviceSettings がありません","Device configuration is missing deviceSettings"));
        // Discover serialized arrays from the decoded resource rather than
        // inferring a GPU family from a hard-coded path or a five-row layout.
        // Updating every explicit table also covers profiles that inherit the
        // Default table without creating new fields or changing GPU matching.
        for(Map.Entry<String,Object> device:devices.entrySet()) {
            Map<String,Object> fields=(Map<String,Object>)device.getValue();
            List<Object> values=(List<Object>)fields.get("renderResolutions");
            if(values==null) continue;
            if(values.isEmpty() || values.size()>32) throw new IOException(Text.t("分辨率表档位数量异常：","解像度テーブルの段階数が異常です：","Abnormal number of resolution grades: ")+device.getKey());
            List<ResolutionSpec> entries=new ArrayList<>();
            for(int i=0;i<values.size();i++) {
                Span width=span(device.getKey(),i,"width"),height=span(device.getKey(),i,"height");
                if(width.value<1 || height.value<1) throw new IOException(Text.t("分辨率字段无效：","解像度フィールドが無効です：","Invalid resolution field: ")+device.getKey()+" / "+i);
                entries.add(new ResolutionSpec(width.value,height.value));
            }
            tables.put(device.getKey(),new ResolutionTable(device.getKey(),entries));
        }
        if(tables.isEmpty()) throw new IOException(Text.t("设备配置没有可编辑的分辨率表","デバイス設定に編集可能な解像度テーブルがありません","The device configuration has no editable resolution table"));
    }

    public FrameRateMenu frameRateMenu(String gpu) {return new FrameRateMenu(this,gpu);}

    // FrameRateMenu edits a freshly decoded copy. Keep the source bytes immutable
    // so previewing support can never change a subsequent resolution transaction.
    Map<String,Object> deviceSettings() {return devices;}
    byte[] originalBytes() {return bytes.clone();}
    byte[] encode() throws IOException {
        ByteArrayOutputStream encoded=new ByteArrayOutputStream(bytes.length);
        write(encoded,"Root",root);
        return encoded.toByteArray();
    }

    @SuppressWarnings("unchecked")
    private static void write(ByteArrayOutputStream out,String type,Object value) throws IOException {
        if(type.equals("int")) {
            int n=(Integer)value;
            writeUnsigned(out,Integer.toUnsignedLong((n<<1)^(n>>31)));
        } else if(type.equals("bool")) {
            out.write(Boolean.TRUE.equals(value)?1:0);
        } else if(type.equals("str")) {
            byte[] utf8=((String)value).getBytes(StandardCharsets.UTF_8);
            writeUnsigned(out,utf8.length);out.write(utf8);
        } else if(type.startsWith("[]")) {
            List<?> list=(List<?>)value;write(out,"int",list.size());
            for(Object item:list) write(out,type.substring(2),item);
        } else if(type.startsWith("{}")) {
            Map<String,Object> entries=(Map<String,Object>)value;write(out,"int",entries.size());
            for(Map.Entry<String,Object> entry:entries.entrySet()) {
                write(out,"str",entry.getKey());write(out,type.substring(2),entry.getValue());
            }
        } else {
            String[] fields=SCHEMAS.get(type);
            Map<String,Object> object=(Map<String,Object>)value;
            int mask=0;
            for(int i=0;i<fields.length;i++) {
                if(object.containsKey(fields[i].substring(0,fields[i].indexOf(':')))) mask|=1<<i;
            }
            writeUnsigned(out,mask);
            for(int i=0;i<fields.length;i++) if((mask&(1<<i))!=0) {
                int separator=fields[i].indexOf(':');
                write(out,fields[i].substring(separator+1),object.get(fields[i].substring(0,separator)));
            }
        }
    }

    private static void writeUnsigned(ByteArrayOutputStream out,long value) {
        while(value>=128) {out.write((int)(value&127)|128);value>>>=7;}
        out.write((int)value);
    }

    public List<ResolutionTable> resolutionTables() {return Collections.unmodifiableList(new ArrayList<>(tables.values()));}

    public ResolutionTable table(String name) throws IOException {
        ResolutionTable table=tables.get(name);
        if(table==null) throw new IOException(Text.t("未找到分辨率表：","解像度テーブルが見つかりません：","Resolution table not found: ")+name);
        return table;
    }

    public ResolutionSpec resolution(String name,int grade) throws IOException {
        ResolutionTable table=table(name);
        if(grade<0 || grade>=table.size()) throw new IOException(Text.t("无效分辨率档位：","無効な解像度段階：","Invalid resolution grade: ")+name+" / "+grade);
        return table.get(grade);
    }

    @SuppressWarnings("unchecked")
    public String previewTableName(String gpu) throws IOException {
        // This is a display hint, never a write selector. All tables are
        // patched, so unknown/overlapping hardware rules cannot leave another
        // GPU family unmodified. Only unambiguous GPU-only rules are used.
        List<String> matches=new ArrayList<>();
        for(String name:tables.keySet()) {
            Map<String,Object> fields=(Map<String,Object>)devices.get(name);
            List<Map<String,Object>> rules=(List<Map<String,Object>>)fields.get("requirements");
            if(rules==null || rules.isEmpty()) continue;
            boolean matched=true;
            for(Map<String,Object> rule:rules) {
                if(!"GraphicsDeviceName".equals(rule.get("Info"))) {matched=false;break;}
                boolean any=false;
                List<String> patterns=(List<String>)rule.get("Values");
                if(patterns==null) {matched=false;break;}
                for(String pattern:patterns) {
                    try {any|=java.util.regex.Pattern.compile(pattern).matcher(gpu).find();}
                    catch(java.util.regex.PatternSyntaxException invalid) {matched=false;break;}
                }
                matched&=any;
            }
            if(matched) matches.add(name);
        }
        if(matches.size()==1) return matches.get(0);
        if(tables.containsKey("Default")) return "Default";
        return tables.keySet().iterator().next();
    }

    public byte[] changeHighest(ResolutionSpec spec) throws IOException {
        byte[] result = bytes.clone();
        for(ResolutionTable table:tables.values()) replaceHighest(result,table,spec);
        // Re-parse the complete edited entry so a schema or varint-layout
        // change cannot turn a resolution edit into an unrelated field edit.
        for(ResolutionTable table:new ProfileConfig(result).tables.values()) {
            if(!table.highest().equals(spec)) throw new IOException(Text.t("修改后的配置校验失败：","変更後の設定の検証に失敗しました：","Verification of the changed configuration failed: ")+table.name);
        }
        return result;
    }

    /** Used for exact legacy-patch verification; production updates every table. */
    public byte[] changeHighest(String name,ResolutionSpec spec) throws IOException {
        byte[] result=bytes.clone();replaceHighest(result,table(name),spec);new ProfileConfig(result);return result;
    }

    private void replaceHighest(byte[] result,ResolutionTable table,ResolutionSpec spec) throws IOException {
        replace(result,span(table.name,table.size()-1,"width"),spec.width);
        replace(result,span(table.name,table.size()-1,"height"),spec.height);
    }

    /** Copy saved highest grades into matching tables in the current entry. */
    public byte[] restoreResolutions(ProfileConfig saved) throws IOException {
        byte[] result = bytes.clone();
        boolean matched=false;
        for(ResolutionTable table:tables.values()) {
            ResolutionTable original=saved.tables.get(table.name);
            if(original==null) continue;
            replaceHighest(result,table,original.highest());
            matched=true;
        }
        if(!matched) throw new IOException(Text.t("原始档位备份与当前配置没有同名分辨率表","元の段階のバックアップと現在の設定に同名の解像度テーブルがありません","The original grade backup has no resolution table with the same name as the current configuration"));
        return result;
    }

    /** Restore common official highest-grade targets; caller must still verify against the manifest MD5. */
    public byte[] restoreKnownOfficialHighest() throws IOException {
        byte[] result = bytes.clone();
        for(ResolutionTable table:tables.values()) {
            ResolutionSpec known=table.size()==5?new ResolutionSpec(2160,1080)
                :table.size()==4?new ResolutionSpec(1680,840):null;
            if(known==null) throw new IOException(Text.t("未知官方分辨率档位数量：","公式の解像度段階数が不明です：","Unknown number of official resolution grades: ")+table.name+" / "+table.size());
            replaceHighest(result,table,known);
        }
        return result;
    }

    /** Recover only the exact legacy entry used before per-resource baselines existed. */
    public byte[] legacyOriginalEntry() throws IOException {
        byte[] result = bytes.clone();
        for (int i=0;i<5;i++) {
            replace(result, span(LEGACY_PROFILE,i,"width"), ORIGINAL[i][0]);
            replace(result, span(LEGACY_PROFILE,i,"height"), ORIGINAL[i][1]);
        }
        // This fingerprint is a migration path for old ADB/helper edits, not
        // an allowlist for new game releases. New releases use their own
        // manifest-authenticated original entry in VerifiedProfile.
        if (!Hashing.sha256(result).equals(OFFICIAL_SHA256)) {
            throw new IOException(Text.t("当前资源不是可恢复原始配置的旧版资源","現在のリソースは元の設定を復元できる旧バージョンのリソースではありません","The current resources are not an older version whose original configuration can be restored"));
        }
        return result;
    }

    private Span span(String name,int index, String field) throws IOException {
        Span s = spans.get("/deviceSettings/"+name+"/renderResolutions/" + index + "/" + field);
        if (s == null) throw new IOException(Text.t("分辨率字段缺失：","解像度フィールドがありません：","Missing resolution field: ")+name+" / "+index+" / "+field);
        return s;
    }

    private static void replace(byte[] target, Span span, int value) throws IOException {
        if (value < 1) throw new IOException(Text.t("目标分辨率必须为正数","目標解像度は正の数である必要があります","The target resolution must be positive"));
        long unsigned = (long)value << 1;
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        do {
            int next = (int)(unsigned & 127); unsigned >>>= 7;
            encoded.write(unsigned == 0 ? next : next | 128);
        } while (unsigned != 0);
        if (encoded.size() != span.size) throw new IOException(Text.t("目标值 "+value+" 需要 "+encoded.size()
            +" 字节，原字段为 "+span.size+" 字节，偏移 "+span.offset+"；未写入",
            "目標値 "+value+" には "+encoded.size()+" バイトが必要ですが、元のフィールドは "+span.size
            +" バイトです（オフセット "+span.offset+"）。書き込みませんでした",
            "Target value "+value+" needs "+encoded.size()+" bytes but the original field has "+span.size
            +" bytes at offset "+span.offset+"; not written"));
        System.arraycopy(encoded.toByteArray(),0,target,span.offset,span.size);
    }

    private Object read(String type, String path, int depth) throws IOException {
        if (depth > 32) throw new IOException(Text.t("配置嵌套过深","設定の入れ子が深すぎます","Configuration nesting is too deep"));
        if (type.startsWith("[]")) {
            int count = integer();
            if (count < 0 || count > 100000) throw new IOException(Text.t("配置数组计数异常","設定配列の要素数が異常です","Abnormal configuration array count"));
            List<Object> result = new ArrayList<>();
            for(int i=0;i<count;i++) result.add(read(type.substring(2),path+"/"+i,depth+1));
            return result;
        }
        if (type.startsWith("{}")) {
            int count = integer();
            if (count < 0 || count > 10000) throw new IOException(Text.t("配置字典计数异常","設定辞書の要素数が異常です","Abnormal configuration dictionary count"));
            Map<String,Object> result = new LinkedHashMap<>();
            for(int i=0;i<count;i++) {
                String key = string();
                if (result.containsKey(key)) throw new IOException(Text.t("配置字典包含重复键","設定辞書に重複したキーがあります","Configuration dictionary contains duplicate keys"));
                result.put(key,read(type.substring(2),path+"/"+key,depth+1));
            }
            return result;
        }
        switch(type) {
            case "int": {
                int start=position, value=integer();
                spans.put(path,new Span(start,position-start,value));
                return value;
            }
            case "str": return string();
            case "bool": {
                int value=byteValue();
                if(value!=0 && value!=1) throw new IOException(Text.t("布尔字段无效","ブール値フィールドが無効です","Invalid boolean field"));
                return value==1;
            }
            default: {
                String[] fields=SCHEMAS.get(type);
                if(fields==null) throw new IOException(Text.t("未知配置类型","不明な設定タイプです","Unknown configuration type"));
                long mask=unsigned();
                if((mask >>> fields.length)!=0) throw new IOException(Text.t("配置含未识别字段：","設定に認識できないフィールドがあります：","Configuration contains unrecognized fields: ")+type+" "+path
                    +Text.t("，偏移 ","、オフセット ",", offset ")+position+Text.t("，字段掩码 0x","、フィールドマスク 0x",", field mask 0x")+Long.toHexString(mask));
                Map<String,Object> result=new LinkedHashMap<>();
                for(int i=0;i<fields.length;i++) if((mask & (1L<<i))!=0) {
                    String[] field=fields[i].split(":",2);
                    result.put(field[0],read(field[1],path+"/"+field[0],depth+1));
                }
                return result;
            }
        }
    }
    private int byteValue() throws IOException {
        if(position>=bytes.length) throw new EOFException(Text.t("配置意外结束","設定が途中で終わっています","Configuration ended unexpectedly"));
        return bytes[position++] & 255;
    }
    private long unsigned() throws IOException {
        long value=0;
        for(int shift=0;shift<=28;shift+=7) {
            int b=byteValue();value|=(long)(b&127)<<shift;
            if((b&128)==0) {
                if(value>0xffffffffL) throw new IOException(Text.t("整数超出范围","整数が範囲外です","Integer out of range"));
                return value;
            }
        }
        throw new IOException(Text.t("配置变长整数无效","設定の可変長整数が無効です","Invalid variable-length integer in configuration"));
    }
    private int integer() throws IOException {
        long value=unsigned(); return (int)((value>>>1)^-(value&1));
    }
    private String string() throws IOException {
        long count=unsigned();
        if(count>bytes.length-position) throw new IOException(Text.t("字符串超出配置边界","文字列が設定の境界を超えています","String exceeds the configuration boundary"));
        String value=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes,position,(int)count)).toString();
        position+=(int)count;return value;
    }
}
