package com.example.plugin.taiwanid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 中華民國國民身分證統一編號的產生與驗證。
 *
 * <p>字母對應數字與檢查碼公式依內政部規格：
 * {@code n1*1 + n2*9 + d1*8 + d2*7 + d3*6 + d4*5 + d5*4 + d6*3 + d7*2 + d8*1 + d9*1 ≡ 0 (mod 10)}，
 * 其中字母轉成兩位數字 {@code n1 n2}。
 */
public final class TaiwanIdGenerator {

    /** 目前仍在核發的 22 個縣市代碼。 */
    public static final List<Region> ACTIVE_REGIONS;
    /** 已停發但仍可能出現在舊證的縣市代碼（L／R／S／Y）。 */
    public static final List<Region> LEGACY_REGIONS;
    /** 26 個官方字母代碼（含舊制）。 */
    public static final List<Region> ALL_REGIONS;

    private static final Map<Character, Region> BY_LETTER = new LinkedHashMap<>();

    static {
        List<Region> all = List.of(
                new Region('A', 10, "臺北市", true),
                new Region('B', 11, "臺中市", true),
                new Region('C', 12, "基隆市", true),
                new Region('D', 13, "臺南市", true),
                new Region('E', 14, "高雄市", true),
                new Region('F', 15, "新北市", true),
                new Region('G', 16, "宜蘭縣", true),
                new Region('H', 17, "桃園市", true),
                new Region('I', 34, "嘉義市", true),
                new Region('J', 18, "新竹縣", true),
                new Region('K', 19, "苗栗縣", true),
                new Region('L', 20, "臺中縣", false),
                new Region('M', 21, "南投縣", true),
                new Region('N', 22, "彰化縣", true),
                new Region('O', 35, "新竹市", true),
                new Region('P', 23, "雲林縣", true),
                new Region('Q', 24, "嘉義縣", true),
                new Region('R', 25, "臺南縣", false),
                new Region('S', 26, "高雄縣", false),
                new Region('T', 27, "屏東縣", true),
                new Region('U', 28, "花蓮縣", true),
                new Region('V', 29, "臺東縣", true),
                new Region('W', 32, "金門縣", true),
                new Region('X', 30, "澎湖縣", true),
                new Region('Y', 31, "陽明山管理局", false),
                new Region('Z', 33, "連江縣", true)
        );
        ALL_REGIONS = all;
        List<Region> active = new ArrayList<>();
        List<Region> legacy = new ArrayList<>();
        for (Region region : all) {
            BY_LETTER.put(region.letter(), region);
            if (region.active()) {
                active.add(region);
            } else {
                legacy.add(region);
            }
        }
        ACTIVE_REGIONS = Collections.unmodifiableList(active);
        LEGACY_REGIONS = Collections.unmodifiableList(legacy);
        if (ACTIVE_REGIONS.size() != 22 || ALL_REGIONS.size() != 26) {
            throw new IllegalStateException("縣市代碼表必須是 22 個現行＋4 個舊制");
        }
    }

    /** 證件類型（#1277）：國民身分證、新式（2021 起）與舊式居留證統一證號。 */
    public enum DocType {
        ID("身分證"),
        ARC_NEW("居留證（新式）"),
        ARC_OLD("居留證（舊式）");

        private final String label;

        DocType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public boolean resident() {
            return this != ID;
        }
    }

    /** 舊式居留證第 2 碼：A／C 為男、B／D 為女；檢查碼用字母代碼的個位數（A→0 … D→3）。 */
    private static final String OLD_ARC_LETTERS = "ABCD";

    public enum Gender {
        MALE(1, "男"),
        FEMALE(2, "女"),
        RESIDENT_MALE(8, "居留證（男）"),
        RESIDENT_FEMALE(9, "居留證（女）");

        private final int digit;
        private final String label;

        Gender(int digit, String label) {
            this.digit = digit;
            this.label = label;
        }

        public int digit() {
            return digit;
        }

        public String label() {
            return label;
        }

        public boolean national() {
            return this == MALE || this == FEMALE;
        }

        public static Gender nationalOf(int digit) {
            if (digit == 1) {
                return MALE;
            }
            if (digit == 2) {
                return FEMALE;
            }
            return null;
        }

        public static Gender ofDigit(int digit) {
            for (Gender gender : values()) {
                if (gender.digit == digit) {
                    return gender;
                }
            }
            return null;
        }
    }

    public static final class Region {
        private final char letter;
        private final int code;
        private final String name;
        private final boolean active;

        Region(char letter, int code, String name, boolean active) {
            this.letter = letter;
            this.code = code;
            this.name = name;
            this.active = active;
        }

        public char letter() {
            return letter;
        }

        /** 字母對應的兩位數字（例如 A＝10、I＝34）。 */
        public int code() {
            return code;
        }

        public String name() {
            return name;
        }

        public boolean active() {
            return active;
        }

        public String displayName() {
            return letter + " " + name;
        }

        public String displayNameWithLegacyMark() {
            return active ? name : name + "（舊制）";
        }
    }

    public static final class Validation {
        private final String normalized;
        private final boolean valid;
        private final String message;
        private final Region region;
        private final Gender gender;
        private final DocType docType;

        Validation(String normalized, boolean valid, String message, Region region, Gender gender) {
            this(normalized, valid, message, region, gender, null);
        }

        Validation(String normalized, boolean valid, String message, Region region, Gender gender, DocType docType) {
            this.normalized = normalized;
            this.valid = valid;
            this.message = message;
            this.region = region;
            this.gender = gender;
            this.docType = docType;
        }

        /** 辨識出的證件類型；格式不符時為 {@code null}。 */
        public DocType docType() {
            return docType;
        }

        /** 縣市與性別的簡短說明，例如「新北市・女」；結果清單與驗碼共用。 */
        public String brief() {
            if (region == null || gender == null) {
                return "";
            }
            String g = gender == Gender.MALE || gender == Gender.RESIDENT_MALE ? "男" : "女";
            String r = region.active() ? region.name() : region.name() + "（舊制）";
            if (docType != null && docType.resident()) {
                return r + "・" + g + (docType == DocType.ARC_NEW ? "・新式居留證" : "・舊式居留證");
            }
            return r + "・" + g;
        }

        public String normalized() {
            return normalized;
        }

        public boolean valid() {
            return valid;
        }

        public String message() {
            return message;
        }

        public Region region() {
            return region;
        }

        public Gender gender() {
            return gender;
        }
    }

    private TaiwanIdGenerator() {
    }

    public static Region regionOf(char letter) {
        return BY_LETTER.get(Character.toUpperCase(letter));
    }

    /** 字母對應的官方兩位數字；未知字母回傳 -1。 */
    public static int letterWeight(char letter) {
        Region region = regionOf(letter);
        return region == null ? -1 : region.code();
    }

    public static boolean isValid(String raw) {
        return validate(raw).valid();
    }

    public static Validation validate(String raw) {
        if (raw == null) {
            return invalid("", "格式／檢查碼無效");
        }
        String normalized = raw.strip().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return invalid("", "請輸入身分證字號");
        }
        if (normalized.matches("[A-Z][A-D][0-9]{8}")) {
            return validateOldResident(normalized);
        }
        if (!normalized.matches("[A-Z][0-9]{9}")) {
            return invalid(normalized, "格式／檢查碼無效");
        }
        Region region = regionOf(normalized.charAt(0));
        if (region == null) {
            return invalid(normalized, "格式／檢查碼無效");
        }
        Gender gender = Gender.ofDigit(normalized.charAt(1) - '0');
        if (gender == null) {
            return invalid(normalized, "格式／檢查碼無效");
        }
        DocType type = gender.national() ? DocType.ID : DocType.ARC_NEW;
        if (!checksumOk(normalized)) {
            return new Validation(normalized, false, "檢查碼無效", region, gender, type);
        }
        String message = "有效 · " + region.displayNameWithLegacyMark() + " · " + gender.label();
        return new Validation(normalized, true, message, region, gender, type);
    }

    private static Validation validateOldResident(String normalized) {
        Region region = regionOf(normalized.charAt(0));
        if (region == null) {
            return invalid(normalized, "格式／檢查碼無效");
        }
        int idx = OLD_ARC_LETTERS.indexOf(normalized.charAt(1));
        Gender gender = idx % 2 == 0 ? Gender.RESIDENT_MALE : Gender.RESIDENT_FEMALE;
        if (!oldResidentChecksumOk(normalized)) {
            return new Validation(normalized, false, "檢查碼無效", region, gender, DocType.ARC_OLD);
        }
        String message = "有效 · " + region.displayNameWithLegacyMark() + " · 居留證（舊式・"
                + (idx % 2 == 0 ? "男" : "女") + "）";
        return new Validation(normalized, true, message, region, gender, DocType.ARC_OLD);
    }

    /** 舊式：第 2 碼字母取代碼個位數（A→0…D→3），其餘與身分證同一組加權。 */
    static boolean oldResidentChecksumOk(String id) {
        Region region = regionOf(id.charAt(0));
        int idx = OLD_ARC_LETTERS.indexOf(id.charAt(1));
        if (region == null || idx < 0 || id.length() != 10) {
            return false;
        }
        int[] digits = new int[9];
        digits[0] = idx;
        for (int i = 1; i < 9; i++) {
            char ch = id.charAt(i + 1);
            if (ch < '0' || ch > '9') {
                return false;
            }
            digits[i] = ch - '0';
        }
        return weightedSum(region.code(), digits) % 10 == 0;
    }

    /**
     * 產生指定證件類型的號碼。{@code gender} 只看男／女（{@code null} 隨機）；
     * 新式居留證第 2 碼為 8（男）／9（女），舊式為 A–D 字母。
     */
    public static String generate(DocType type, Region region, Gender gender, Random random) {
        if (type == null || type == DocType.ID) {
            return generate(region, gender, random);
        }
        Objects.requireNonNull(random, "random");
        Region pickedRegion = region != null ? region : pickActive(random);
        boolean male;
        if (gender == null) {
            male = random.nextBoolean();
        } else if (gender == Gender.MALE || gender == Gender.RESIDENT_MALE) {
            male = true;
        } else {
            male = false;
        }
        int[] digits = new int[9];
        char second;
        if (type == DocType.ARC_NEW) {
            digits[0] = male ? 8 : 9;
            second = (char) ('0' + digits[0]);
        } else {
            int idx = (male ? 0 : 1) + (random.nextBoolean() ? 2 : 0);
            digits[0] = idx;
            second = OLD_ARC_LETTERS.charAt(idx);
        }
        for (int i = 1; i < 8; i++) {
            digits[i] = random.nextInt(10);
        }
        digits[8] = checksumDigit(pickedRegion.code(), digits);
        StringBuilder id = new StringBuilder(10);
        id.append(pickedRegion.letter()).append(second);
        for (int i = 1; i < 9; i++) {
            id.append(digits[i]);
        }
        return id.toString();
    }

    public static List<String> generate(DocType type, Region region, Gender gender, int count, Random random) {
        if (count < 1) {
            throw new IllegalArgumentException("count 必須 ≥ 1");
        }
        List<String> ids = new ArrayList<>(count);
        int guard = 0;
        while (ids.size() < count) {
            String id = generate(type, region, gender, random);
            if (!ids.contains(id)) {
                ids.add(id);
            }
            if (++guard > count * 20 + 100) {
                throw new IllegalStateException("無法產生足夠的不重複證號");
            }
        }
        return ids;
    }

    public static String generate(Region region, Gender gender) {
        return generate(region, gender, ThreadLocalRandom.current());
    }

    /**
     * 產生一筆國民身分證字號。{@code region} 為 {@code null} 時從 22 個現行縣市隨機；
     * {@code gender} 為 {@code null} 時在男／女間隨機。只產生性別碼 1／2 的標準身分證。
     */
    public static String generate(Region region, Gender gender, Random random) {
        Objects.requireNonNull(random, "random");
        Region pickedRegion = region != null ? region : pickActive(random);
        Gender pickedGender = gender != null ? gender : pickNationalGender(random);
        if (!pickedGender.national()) {
            throw new IllegalArgumentException("產生器只支援標準身分證性別碼 1／2");
        }
        int[] digits = new int[9];
        digits[0] = pickedGender.digit();
        for (int i = 1; i < 8; i++) {
            digits[i] = random.nextInt(10);
        }
        digits[8] = checksumDigit(pickedRegion.code(), digits);
        StringBuilder id = new StringBuilder(10);
        id.append(pickedRegion.letter());
        for (int digit : digits) {
            id.append(digit);
        }
        return id.toString();
    }

    public static List<String> generate(Region region, Gender gender, int count) {
        return generate(region, gender, count, ThreadLocalRandom.current());
    }

    public static List<String> generate(Region region, Gender gender, int count, Random random) {
        if (count < 1) {
            throw new IllegalArgumentException("count 必須 ≥ 1");
        }
        List<String> ids = new ArrayList<>(count);
        // 同一組條件下碰撞機率極低；仍去重並重試，避免畫面出現重複列。
        int guard = 0;
        while (ids.size() < count) {
            String id = generate(region, gender, random);
            if (!ids.contains(id)) {
                ids.add(id);
            }
            if (++guard > count * 20 + 100) {
                throw new IllegalStateException("無法產生足夠的不重複身分證字號");
            }
        }
        return ids;
    }

    static boolean checksumOk(String id) {
        Region region = regionOf(id.charAt(0));
        if (region == null || id.length() != 10) {
            return false;
        }
        int[] digits = new int[9];
        for (int i = 0; i < 9; i++) {
            char ch = id.charAt(i + 1);
            if (ch < '0' || ch > '9') {
                return false;
            }
            digits[i] = ch - '0';
        }
        return weightedSum(region.code(), digits) % 10 == 0;
    }

    /**
     * 依前 8 碼（不含檢查碼）算出檢查碼 d9，使加權和為 10 的倍數。
     *
     * @param digits 長度 9，最後一碼會被忽略並由回傳值取代
     */
    static int checksumDigit(int letterCode, int[] digits) {
        int[] prefix = digits.clone();
        prefix[8] = 0;
        int remainder = weightedSum(letterCode, prefix) % 10;
        return (10 - remainder) % 10;
    }

    /** {@code n1*1 + n2*9 + d1*8 + … + d8*1 + d9*1}。 */
    static int weightedSum(int letterCode, int[] digits) {
        if (digits.length != 9) {
            throw new IllegalArgumentException("身分證數字必須是 9 碼");
        }
        int n1 = letterCode / 10;
        int n2 = letterCode % 10;
        int sum = n1 * 1 + n2 * 9;
        int[] weights = {8, 7, 6, 5, 4, 3, 2, 1, 1};
        for (int i = 0; i < 9; i++) {
            sum += digits[i] * weights[i];
        }
        return sum;
    }

    private static Validation invalid(String normalized, String message) {
        return new Validation(normalized, false, message, null, null);
    }

    private static Region pickActive(Random random) {
        return ACTIVE_REGIONS.get(random.nextInt(ACTIVE_REGIONS.size()));
    }

    private static Gender pickNationalGender(Random random) {
        return random.nextBoolean() ? Gender.MALE : Gender.FEMALE;
    }
}
