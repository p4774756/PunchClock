package eu.rekawek.coffeegb.memory.cart;

import eu.rekawek.coffeegb.AddressSpace;
import eu.rekawek.coffeegb.memory.cart.battery.Battery;
import eu.rekawek.coffeegb.memory.cart.type.*;


public class Cartridge implements AddressSpace {

    public enum GameboyTypeFlag {
        UNIVERSAL, CGB, NON_CGB;

        private static GameboyTypeFlag getFlag(int value) {
            if (value == 0x80) {
                return UNIVERSAL;
            } else if (value == 0xc0) {
                return CGB;
            } else {
                return NON_CGB;
            }
        }
    }

    public enum GameboyType {
        FORCE_DMG, FORCE_CGB, AUTOMATIC
    }

    private final AddressSpace addressSpace;

    private final boolean gbc;

    private final String title;

    private final Battery battery;

    private final boolean useBootstrap;

    private final boolean hasBattery;

    /**
     * SysHelper 移植：ROM 內容由外掛讀好（含 ZIP 解壓與 zip-slip 檢查）後傳進來；電池存檔交給外掛提供的 {@link Battery}
     * （不寫任何檔案、不帶開機 ROM，一律直接從 0x100 開始執行）。
     *
     * @param battery 有電池的卡匣用這個存 SRAM；{@code null} 表示不存
     */
    public Cartridge(byte[] romBytes, Battery battery) {
        if (romBytes == null || romBytes.length < 0x150) {
            throw new IllegalArgumentException("ROM 太小");
        }
        int[] rom = new int[romBytes.length];
        for (int i = 0; i < romBytes.length; i++) {
            rom[i] = romBytes[i] & 0xff;
        }
        CartridgeType type = CartridgeType.getById(rom[0x0147]);
        title = getTitle(rom);
        GameboyTypeFlag gameboyType = GameboyTypeFlag.getFlag(rom[0x0143]);
        int romBanks = getRomBanks(rom[0x0148]);
        int ramBanks = getRamBanks(rom[0x0149]);
        if (ramBanks == 0 && type.isRam()) {
            ramBanks = 1;
        }
        // ROM 檔比標頭宣告的小（自製或裁切過的 ROM）時補 0xff，避免切換 bank 時越界
        if (rom.length < romBanks * 0x4000) {
            int[] padded = new int[romBanks * 0x4000];
            java.util.Arrays.fill(padded, 0xff);
            System.arraycopy(rom, 0, padded, 0, rom.length);
            rom = padded;
        }
        this.hasBattery = type.isBattery();
        if (type.isBattery() && battery != null) {
            this.battery = battery;
        } else {
            this.battery = Battery.NULL_BATTERY;
        }

        if (type.isMbc1()) {
            addressSpace = new Mbc1(rom, this.battery, romBanks, ramBanks);
        } else if (type.isMbc2()) {
            addressSpace = new Mbc2(rom, this.battery);
        } else if (type.isMbc3()) {
            addressSpace = new Mbc3(rom, this.battery, ramBanks);
        } else if (type.isMbc5()) {
            addressSpace = new Mbc5(rom, this.battery, ramBanks);
        } else {
            addressSpace = new Rom(rom, type, romBanks, ramBanks);
        }

        if (gameboyType == Cartridge.GameboyTypeFlag.NON_CGB) {
            gbc = false;
        } else {
            gbc = true;
        }
        this.useBootstrap = false;
    }

    /** 卡匣有沒有電池（會存 SRAM）。 */
    public boolean hasBattery() {
        return hasBattery;
    }

    private String getTitle(int[] rom) {
        StringBuilder t = new StringBuilder();
        for (int i = 0x0134; i < 0x0143; i++) {
            char c = (char) rom[i];
            if (c == 0) {
                break;
            }
            t.append(c);
        }
        return t.toString();
    }

    public String getTitle() {
        return title;
    }

    public boolean isGbc() {
        return gbc;
    }

    public boolean isUseBootstrap() {
        return useBootstrap;
    }

    @Override
    public boolean accepts(int address) {
        return addressSpace.accepts(address) || address == 0xff50;
    }

    @Override
    public void setByte(int address, int value) {
        if (address != 0xff50) {
            addressSpace.setByte(address, value);
        }
    }

    @Override
    public int getByte(int address) {
        if (address == 0xff50) {
            return 0xff;
        }
        return addressSpace.getByte(address);
    }

    public void flushBattery() {
        battery.flush();
    }

    private static int getRomBanks(int id) {
        switch (id) {
            case 0:
                return 2;

            case 1:
                return 4;

            case 2:
                return 8;

            case 3:
                return 16;

            case 4:
                return 32;

            case 5:
                return 64;

            case 6:
                return 128;

            case 7:
                return 256;

            case 0x52:
                return 72;

            case 0x53:
                return 80;

            case 0x54:
                return 96;

            default:
                throw new IllegalArgumentException("Unsupported ROM size: " + Integer.toHexString(id));
        }
    }

    private static int getRamBanks(int id) {
        switch (id) {
            case 0:
                return 0;

            case 1:
                return 1;

            case 2:
                return 1;

            case 3:
                return 4;

            case 4:
                return 16;

            default:
                throw new IllegalArgumentException("Unsupported RAM size: " + Integer.toHexString(id));
        }
    }
}
