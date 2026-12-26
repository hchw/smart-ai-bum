package io.dsh.smartalbum;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class LabelDictionaryTest {
    @Test
    public void mapsEnglishLabelsToChineseSearchTerms() {
        LabelDictionary.LabelResult result = LabelDictionary.describe(Arrays.asList("Cat", "Kitten", "Pet"));
        assertTrue(result.labelsEnNorm.contains("|cat|"));
        assertTrue(result.labelsZhNorm.contains("|猫|"));
        assertTrue(result.labelsZhNorm.contains("|宠物|"));
        assertTrue(result.labelsDisplay.startsWith("猫"));
    }

    @Test
    public void unknownLabelsStaySearchableInEnglish() {
        LabelDictionary.LabelResult result = LabelDictionary.describe(Arrays.asList("Unmapped Label"));
        assertTrue(result.labelsEnNorm.contains("|unmappedlabel|"));
        assertTrue(result.labelsDisplay.contains("Unmapped Label"));
    }

    @Test
    public void compactRemovesWhitespaceAndLowercases() {
        assertEquals("poweroff", LabelDictionary.compact(" Power  Off\u00A0"));
        assertEquals("火锅店", LabelDictionary.compact("火 锅\n店"));
        assertFalse(LabelDictionary.compact("Invoice 发票").isEmpty());
    }

    @Test
    public void folderSynonymsLetUsersSearchByChineseAlbumName() {
        String wechat = LabelDictionary.folderAliases("WeiXin", "Pictures/WeiXin/");
        assertTrue(wechat.contains("微信"));
        String screenshot = LabelDictionary.folderAliases("Screenshots", "Pictures/Screenshots/");
        assertTrue(screenshot.contains("截图"));
        assertEquals("", LabelDictionary.folderAliases("Random", "Pictures/Random/"));
    }
}
