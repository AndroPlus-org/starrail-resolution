package io.rikka.starrailresolution.core;

import java.util.*;
import java.util.regex.*;

/** Reclaims an exact number of bytes from an OR-list without changing the set of matching GPUs. */
final class GpuRuleSpace {
    private static final Pattern SIMPLE=Pattern.compile("([A-Za-z0-9 _-]+\\.\\*)([0-9]+)");
    private static final Pattern GROUP=Pattern.compile("([A-Za-z0-9 _-]+\\.\\*)\\(([0-9]+(?:\\|[0-9]+)+)\\)(?:\\{1\\})?(?:\\(\\))*");
    private static final String TRIAL="(?:Adreno.*7(?:4|5)0)";
    private static final List<String> TRIAL_PAIR=Arrays.asList("Adreno.*750","Adreno.*740");

    private GpuRuleSpace() {}

    static boolean compact(List<List<String>> lists,int required) {
        // Reproduce the already deployed two-byte layout exactly. Existing
        // test installations can therefore disable it and later re-enable it.
        if(required==2) for(List<String> list:lists) {
            int i=Collections.indexOfSubList(list,TRIAL_PAIR);
            if(i>=0 && saving(list.size(),TRIAL_PAIR,TRIAL)==required) {
                replace(list,i,2,Collections.singletonList(TRIAL));return true;
            }
        }
        for(List<String> list:lists) {
            for(int start=0;start<list.size();start++) {
                Matcher first=SIMPLE.matcher(list.get(start));
                if(!first.matches()) continue;
                String prefix=first.group(1);
                StringBuilder alternatives=new StringBuilder(first.group(2));
                // Factor a literal prefix only. Each original suffix is a digit
                // string, so alternation cannot change precedence or escaping.
                for(int next=start+1;next<list.size();next++) {
                    Matcher item=SIMPLE.matcher(list.get(next));
                    if(!item.matches() || !prefix.equals(item.group(1))) break;
                    alternatives.append('|').append(item.group(2));
                    List<String> input=list.subList(start,next+1);
                    String combined=prefix+"("+alternatives+")";
                    int extra=saving(list.size(),input,combined)-required;
                    if(extra<0 || extra==1) continue;
                    // {1} and empty groups have no effect on the match. Use
                    // them to keep every manifest offset and entry size intact.
                    if((extra&1)!=0) {combined+="{1}";extra-=3;}
                    StringBuilder sized=new StringBuilder(combined);
                    for(int n=0;n<extra;n+=2) sized.append("()");
                    String result=sized.toString();
                    if(saving(list.size(),input,result)!=required) continue;
                    replace(list,start,input.size(),Collections.singletonList(result));return true;
                }
            }
        }
        return false;
    }

    static boolean expand(List<List<String>> lists,int required) {
        List<List<String>> originalLists=copy(lists);
        for(List<String> list:lists) for(int i=0;i<list.size();i++) {
            String combined=list.get(i);
            List<String> originals=new ArrayList<>();
            if(combined.equals(TRIAL)) originals.addAll(TRIAL_PAIR);
            else {
                Matcher group=GROUP.matcher(combined);
                if(!group.matches()) continue;
                for(String tail:group.group(2).split("\\|")) originals.add(group.group(1)+tail);
            }
            int oldCount=list.size()+originals.size()-1;
            if(saving(oldCount,originals,combined)==required) {
                replace(list,i,1,originals);
                // Only expand a layout our encoder would produce here. A native
                // alternation elsewhere in the resource is not an undo marker.
                List<List<String>> replay=copy(lists);
                if(compact(replay,required) && replay.equals(originalLists)) return true;
                replace(list,i,originals.size(),Collections.singletonList(combined));
            }
        }
        return false;
    }

    private static List<List<String>> copy(List<List<String>> lists) {
        List<List<String>> result=new ArrayList<>();
        for(List<String> list:lists) result.add(new ArrayList<>(list));
        return result;
    }

    // These regexes consist entirely of ASCII. Strings have unsigned-varint
    // lengths; array counts use signed zig-zag varints even though nonnegative.
    private static int saving(int oldCount,List<String> originals,String combined) {
        int newCount=oldCount-originals.size()+1;
        int bytes=varintSize(oldCount*2)-varintSize(newCount*2);
        for(String original:originals) bytes+=varintSize(original.length())+original.length();
        return bytes-varintSize(combined.length())-combined.length();
    }
    private static int varintSize(int value) {
        int n=1;
        while((value>>>=7)!=0) n++;
        return n;
    }
    private static void replace(List<String> list,int start,int count,List<String> replacement) {
        list.subList(start,start+count).clear();
        list.addAll(start,replacement);
    }
}
