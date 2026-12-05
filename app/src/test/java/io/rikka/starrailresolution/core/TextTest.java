package io.rikka.starrailresolution.core;

import java.io.IOException;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class TextTest {
    @After public void restoreDefaultLanguage() {Text.setLanguage(null);}

    @Test public void defaultsToChineseAndSelectsJapaneseOnlyForJapaneseTags() {
        Text.setLanguage(null);
        assertEquals("zh",Text.language());
        assertEquals("国服",GameTarget.CHINA.displayName());
        for(String tag:new String[]{"ja","ja-JP","ja_JP"}) {
            Text.setLanguage(tag);
            assertEquals(Text.JAPANESE,Text.language());
            assertEquals("中国版",GameTarget.CHINA.displayName());
        }
        for(String tag:new String[]{"","zh","zh-CN","en","jav"}) {
            Text.setLanguage(tag);
            assertEquals("zh",Text.language());
        }
    }

    @Test public void workerErrorsFollowTheSelectedLanguage() {
        Text.setLanguage("ja");
        IOException failure=assertThrows(IOException.class,()->ResolutionSpec.forLongEdge(100,3840,2560));
        assertEquals("長辺は 720 ～ 3840 の範囲で指定してください",failure.getMessage());
        Text.setLanguage("zh");
        failure=assertThrows(IOException.class,()->ResolutionSpec.forLongEdge(100,3840,2560));
        assertEquals("长边须在 720 至 3840 之间",failure.getMessage());
    }
}
