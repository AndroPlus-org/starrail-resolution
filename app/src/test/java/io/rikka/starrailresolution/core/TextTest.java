package io.rikka.starrailresolution.core;

import java.io.IOException;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class TextTest {
    @After public void restoreDefaultLanguage() {Text.setLanguage(null);}

    @Test public void defaultsToChineseAndSelectsSupportedLanguagesByTag() {
        Text.setLanguage(null);
        assertEquals(Text.CHINESE,Text.language());
        assertEquals("国服",GameTarget.CHINA.displayName());
        for(String tag:new String[]{"ja","ja-JP","ja_JP"}) {
            Text.setLanguage(tag);
            assertEquals(Text.JAPANESE,Text.language());
            assertEquals("中国版",GameTarget.CHINA.displayName());
        }
        for(String tag:new String[]{"en","en-US","en_GB"}) {
            Text.setLanguage(tag);
            assertEquals(Text.ENGLISH,Text.language());
            assertEquals("China",GameTarget.CHINA.displayName());
        }
        for(String tag:new String[]{"","zh","zh-CN","ko","jav","eng"}) {
            Text.setLanguage(tag);
            assertEquals(Text.CHINESE,Text.language());
        }
    }

    @Test public void workerErrorsFollowTheSelectedLanguage() {
        Text.setLanguage("ja");
        IOException failure=assertThrows(IOException.class,()->ResolutionSpec.forLongEdge(100,3840,2560));
        assertEquals("長辺は 720 ～ 3840 の範囲で指定してください",failure.getMessage());
        Text.setLanguage("en");
        failure=assertThrows(IOException.class,()->ResolutionSpec.forLongEdge(100,3840,2560));
        assertEquals("The long edge must be between 720 and 3840",failure.getMessage());
        Text.setLanguage("zh");
        failure=assertThrows(IOException.class,()->ResolutionSpec.forLongEdge(100,3840,2560));
        assertEquals("长边须在 720 至 3840 之间",failure.getMessage());
    }
}
