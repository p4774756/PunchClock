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
        assertEquals("格式／檢查碼無效", TaiwanIdGenerator.validate("AA23456789").message());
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
}
