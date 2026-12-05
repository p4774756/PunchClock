package com.example.plugin.taiwanid;

import com.example.plugin.taiwanid.TaiwanIdGenerator.Gender;
import com.example.plugin.taiwanid.TaiwanIdGenerator.Region;
import com.example.plugin.taiwanid.TaiwanIdGenerator.Validation;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class TaiwanIdGeneratorTest {

    /** 內政部官方字母對應數字。 */
    private static final int[] OFFICIAL_WEIGHTS = {
            10, 11, 12, 13, 14, 15, 16, 17, 34, 18, 19, 20, 21, 22, 35, 23,
            24, 25, 26, 27, 28, 29, 32, 30, 31, 33
    };

    @Test
    public void allTwentySixLettersHaveOfficialWeights() {
        assertEquals(26, TaiwanIdGenerator.ALL_REGIONS.size());
        assertEquals(22, TaiwanIdGenerator.ACTIVE_REGIONS.size());
        assertEquals(4, TaiwanIdGenerator.LEGACY_REGIONS.size());
        for (int i = 0; i < 26; i++) {
            char letter = (char) ('A' + i);
            assertEquals("weight " + letter, OFFICIAL_WEIGHTS[i], TaiwanIdGenerator.letterWeight(letter));
            assertEquals(OFFICIAL_WEIGHTS[i], TaiwanIdGenerator.letterWeight(Character.toLowerCase(letter)));
            Region region = TaiwanIdGenerator.regionOf(letter);
            assertNotNull(region);
            assertEquals(letter, region.letter());
        }
        assertEquals(-1, TaiwanIdGenerator.letterWeight('1'));
        assertEquals(-1, TaiwanIdGenerator.letterWeight('@'));
    }

    @Test
    public void activeRegionsAreTheTwentyTwoCurrentCountiesAndCities() {
        StringBuilder letters = new StringBuilder();
        for (Region region : TaiwanIdGenerator.ACTIVE_REGIONS) {
            assertTrue(region.name() + " should be active", region.active());
            letters.append(region.letter());
        }
        assertEquals("ABCDEFGHIJKMNOPQTUVWXZ", letters.toString());
        StringBuilder legacy = new StringBuilder();
        for (Region region : TaiwanIdGenerator.LEGACY_REGIONS) {
            assertFalse(region.active());
            legacy.append(region.letter());
        }
        assertEquals("LRSY", legacy.toString());
        assertEquals("臺中縣", TaiwanIdGenerator.regionOf('L').name());
        assertEquals("臺南縣", TaiwanIdGenerator.regionOf('R').name());
        assertEquals("高雄縣", TaiwanIdGenerator.regionOf('S').name());
        assertEquals("陽明山管理局", TaiwanIdGenerator.regionOf('Y').name());
    }

    @Test
    public void wellKnownTestIdA123456789IsValid() {
        Validation result = TaiwanIdGenerator.validate("A123456789");
        assertTrue(result.message(), result.valid());
        assertEquals("A123456789", result.normalized());
        assertEquals("臺北市", result.region().name());
        assertEquals(Gender.MALE, result.gender());
        assertEquals("有效 · 臺北市 · 男", result.message());
        assertTrue(TaiwanIdGenerator.isValid("A123456789"));
        assertTrue(TaiwanIdGenerator.isValid("  a123456789  "));
    }

    @Test
    public void checksumFormulaMatchesOfficialWeights() {
        // A=10 → n1=1, n2=0；A123456789 加權和 = 130。
        int[] digits = {1, 2, 3, 4, 5, 6, 7, 8, 9};
        assertEquals(130, TaiwanIdGenerator.weightedSum(10, digits));
        assertEquals(0, 130 % 10);
        assertEquals(9, TaiwanIdGenerator.checksumDigit(10, new int[] {1, 2, 3, 4, 5, 6, 7, 8, 0}));
        assertTrue(TaiwanIdGenerator.checksumOk("A123456789"));
    }

    @Test
    public void thousandsOfGeneratedIdsHaveValidChecksumAndFormat() {
        Random random = new Random(20261202L);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            String id = TaiwanIdGenerator.generate(null, null, random);
            assertTrue(id, id.matches("[A-Z][12][0-9]{8}"));
            assertTrue(id, TaiwanIdGenerator.ACTIVE_REGIONS.contains(TaiwanIdGenerator.regionOf(id.charAt(0))));
            Validation result = TaiwanIdGenerator.validate(id);
            assertTrue(id + " → " + result.message(), result.valid());
            assertNotEquals(Gender.RESIDENT_MALE, result.gender());
            assertNotEquals(Gender.RESIDENT_FEMALE, result.gender());
            seen.add(id);
        }
        assertEquals(10_000, seen.size());
    }

    @Test
    public void generatedIdsHonorCityAndGenderFilters() {
        Random random = new Random(7L);
        for (Region region : TaiwanIdGenerator.ACTIVE_REGIONS) {
            for (Gender gender : new Gender[] {Gender.MALE, Gender.FEMALE}) {
                List<String> ids = TaiwanIdGenerator.generate(region, gender, 25, random);
                assertEquals(25, ids.size());
                for (String id : ids) {
                    assertEquals(region.letter(), id.charAt(0));
                    assertEquals('0' + gender.digit(), id.charAt(1));
                    Validation result = TaiwanIdGenerator.validate(id);
                    assertTrue(id, result.valid());
                    assertEquals(region, result.region());
                    assertEquals(gender, result.gender());
                }
            }
        }
    }

    @Test
    public void generatorRejectsResidentGenderCodes() {
        try {
            TaiwanIdGenerator.generate(TaiwanIdGenerator.regionOf('A'), Gender.RESIDENT_MALE, new Random(1));
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("1／2"));
        }
    }

    @Test
    public void validatorAcceptsAllTwentySixLettersIncludingLegacy() {
        Random random = new Random(99L);
        for (Region region : TaiwanIdGenerator.ALL_REGIONS) {
            String id = TaiwanIdGenerator.generate(region, Gender.FEMALE, random);
            Validation result = TaiwanIdGenerator.validate(id);
            assertTrue(id + " " + result.message(), result.valid());
            assertEquals(region, result.region());
            assertEquals(Gender.FEMALE, result.gender());
            if (region.active()) {
                assertEquals("有效 · " + region.name() + " · 女", result.message());
            } else {
                assertEquals("有效 · " + region.name() + "（舊制） · 女", result.message());
            }
        }
    }

    @Test
    public void validatorAcceptsResidentCertificateGenderDigits() {
        String maleResident = forceChecksum("A8", "2345678");
        String femaleResident = forceChecksum("Z9", "0000000");
        Validation male = TaiwanIdGenerator.validate(maleResident);
        assertTrue(male.message(), male.valid());
        assertEquals(Gender.RESIDENT_MALE, male.gender());
        assertEquals("有效 · 臺北市 · 居留證（男）", male.message());
        Validation female = TaiwanIdGenerator.validate(femaleResident);
        assertTrue(female.message(), female.valid());
        assertEquals(Gender.RESIDENT_FEMALE, female.gender());
        assertEquals("連江縣", female.region().name());
    }

    @Test
    public void invalidEdgeCases() {
        assertFalse(TaiwanIdGenerator.validate(null).valid());
        assertEquals("格式／檢查碼無效", TaiwanIdGenerator.validate(null).message());
        assertEquals("請輸入身分證字號", TaiwanIdGenerator.validate("").message());
        assertEquals("請輸入身分證字號", TaiwanIdGenerator.validate("   ").message());
        assertEquals("格式／檢查碼無效", TaiwanIdGenerator.validate("A12345678").message()); // 太短
        assertEquals("格式／檢查碼無效", TaiwanIdGenerator.validate("A1234567890").message()); // 太長
        assertEquals("格式／檢查碼無效", TaiwanIdGenerator.validate("1234567890").message());
        // #1277：第 2 碼 A–D 現在是舊式居留證格式，檢查碼不對時回報檢查碼無效
        assertEquals("檢查碼無效", TaiwanIdGenerator.validate("AA23456789").message());
        assertEquals("格式／檢查碼無效", TaiwanIdGenerator.validate("AE23456789").message());
        assertEquals("格式／檢查碼無效", TaiwanIdGenerator.validate("A12345678X").message());
        assertEquals("格式／檢查碼無效", TaiwanIdGenerator.validate("A023456789").message()); // 性別碼 0
        assertEquals("格式／檢查碼無效", TaiwanIdGenerator.validate("A323456789").message()); // 性別碼 3
        assertNull(TaiwanIdGenerator.validate("A023456789").region());

        Validation badChecksum = TaiwanIdGenerator.validate("A123456780");
        assertFalse(badChecksum.valid());
        assertEquals("檢查碼無效", badChecksum.message());
        assertEquals("臺北市", badChecksum.region().name());
        assertEquals(Gender.MALE, badChecksum.gender());

        String valid = "A123456789";
        for (int d = 0; d <= 9; d++) {
            if (d == 9) {
                continue;
            }
            String flipped = valid.substring(0, 9) + d;
            assertFalse(flipped, TaiwanIdGenerator.isValid(flipped));
        }
    }

    @Test
    public void oddLetterWeightsIAndOUseThirtyFourAndThirtyFive() {
        assertEquals(34, TaiwanIdGenerator.letterWeight('I'));
        assertEquals(35, TaiwanIdGenerator.letterWeight('O'));
        Random random = new Random(123L);
        String chiayi = TaiwanIdGenerator.generate(TaiwanIdGenerator.regionOf('I'), Gender.MALE, random);
        String hsinchu = TaiwanIdGenerator.generate(TaiwanIdGenerator.regionOf('O'), Gender.FEMALE, random);
        assertTrue(chiayi, TaiwanIdGenerator.isValid(chiayi));
        assertTrue(hsinchu, TaiwanIdGenerator.isValid(hsinchu));
        assertEquals("嘉義市", TaiwanIdGenerator.validate(chiayi).region().name());
        assertEquals("新竹市", TaiwanIdGenerator.validate(hsinchu).region().name());
    }

    private static String forceChecksum(String prefix, String middleSeven) {
        Region region = TaiwanIdGenerator.regionOf(prefix.charAt(0));
        int[] digits = new int[9];
        digits[0] = prefix.charAt(1) - '0';
        for (int i = 0; i < 7; i++) {
            digits[i + 1] = middleSeven.charAt(i) - '0';
        }
        digits[8] = TaiwanIdGenerator.checksumDigit(region.code(), digits);
        return prefix + middleSeven + digits[8];
    }

    // ---- #1277 居留證統一證號 ----

    /** 獨立於產生器的檢查碼算法（逐字元轉兩位數字後加權），避免測試與實作用同一支函式。 */
    private static boolean independentChecksum(String id, boolean oldFormat) {
        int[] letterCodes = {10, 11, 12, 13, 14, 15, 16, 17, 34, 18, 19, 20, 21, 22, 35, 23, 24, 25, 26, 27, 28, 29, 32, 30, 31, 33};
        int code = letterCodes[id.charAt(0) - 'A'];
        int second = oldFormat ? "ABCD".indexOf(id.charAt(1)) : id.charAt(1) - '0';
        StringBuilder seq = new StringBuilder().append(code).append(second).append(id.substring(2));
        int[] w = {1, 9, 8, 7, 6, 5, 4, 3, 2, 1, 1};
        int sum = 0;
        for (int k = 0; k < 11; k++) {
            sum += (seq.charAt(k) - '0') * w[k];
        }
        return sum % 10 == 0;
    }

    @Test
    public void newResidentCertificateGeneratedIdsAreValid() {
        Random random = new Random(1277L);
        for (int i = 0; i < 3000; i++) {
            String id = TaiwanIdGenerator.generate(TaiwanIdGenerator.DocType.ARC_NEW, null, null, random);
            assertTrue(id, id.matches("[A-Z][89][0-9]{8}"));
            assertTrue(id, independentChecksum(id, false));
            Validation v = TaiwanIdGenerator.validate(id);
            assertTrue(id + v.message(), v.valid());
            assertEquals(TaiwanIdGenerator.DocType.ARC_NEW, v.docType());
        }
        String male = TaiwanIdGenerator.generate(TaiwanIdGenerator.DocType.ARC_NEW, TaiwanIdGenerator.regionOf('F'), Gender.MALE, random);
        assertEquals("F8", male.substring(0, 2));
        String female = TaiwanIdGenerator.generate(TaiwanIdGenerator.DocType.ARC_NEW, TaiwanIdGenerator.regionOf('F'), Gender.FEMALE, random);
        assertEquals("F9", female.substring(0, 2));
        assertTrue(TaiwanIdGenerator.isValid("A800000014"));
    }

    @Test
    public void oldResidentCertificateGeneratedIdsAreValid() {
        Random random = new Random(12770L);
        boolean[] seenSecond = new boolean[4];
        for (int i = 0; i < 4000; i++) {
            String id = TaiwanIdGenerator.generate(TaiwanIdGenerator.DocType.ARC_OLD, null, null, random);
            assertTrue(id, id.matches("[A-Z][A-D][0-9]{8}"));
            assertTrue(id, independentChecksum(id, true));
            Validation v = TaiwanIdGenerator.validate(id);
            assertTrue(id + v.message(), v.valid());
            assertEquals(TaiwanIdGenerator.DocType.ARC_OLD, v.docType());
            seenSecond["ABCD".indexOf(id.charAt(1))] = true;
        }
        for (boolean b : seenSecond) {
            assertTrue("A–D 四種第 2 碼都會出現", b);
        }
        String m = TaiwanIdGenerator.generate(TaiwanIdGenerator.DocType.ARC_OLD, TaiwanIdGenerator.regionOf('A'), Gender.MALE, random);
        assertTrue(m, "AC".indexOf(m.charAt(1)) >= 0);
        String f = TaiwanIdGenerator.generate(TaiwanIdGenerator.DocType.ARC_OLD, TaiwanIdGenerator.regionOf('A'), Gender.FEMALE, random);
        assertTrue(f, "BD".indexOf(f.charAt(1)) >= 0);
    }

    @Test
    public void knownOldResidentExamplesAndInvalidCases() {
        // A=10、第二碼 A→0：1*1+0*9+0*8+1*7+2*6+3*5+4*4+5*3+6*2+7*1+5 = 90
        Validation ok = TaiwanIdGenerator.validate("AA12345675");
        assertTrue(ok.message(), ok.valid());
        assertEquals(TaiwanIdGenerator.DocType.ARC_OLD, ok.docType());
        assertEquals("有效 · 臺北市 · 居留證（舊式・男）", ok.message());
        assertEquals("臺北市・男・舊式居留證", ok.brief());
        assertFalse(TaiwanIdGenerator.validate("AA12345670").valid());
        assertEquals("檢查碼無效", TaiwanIdGenerator.validate("AA12345670").message());
        assertFalse(TaiwanIdGenerator.validate("AE12345675").valid());
        Validation newOk = TaiwanIdGenerator.validate("A800000014");
        assertEquals(TaiwanIdGenerator.DocType.ARC_NEW, newOk.docType());
        assertEquals(TaiwanIdGenerator.DocType.ID, TaiwanIdGenerator.validate("A123456789").docType());
        assertEquals("臺北市・男", TaiwanIdGenerator.validate("A123456789").brief());
    }
}
