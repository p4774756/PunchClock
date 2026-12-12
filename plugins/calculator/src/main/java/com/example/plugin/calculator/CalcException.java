package com.example.plugin.calculator;

/** 計算錯誤（除以零、超出範圍、格式錯誤…）；訊息是給使用者看的繁中短句。 */
final class CalcException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    CalcException(String message) {
        super(message);
    }
}
