package com.example.plugin.quote;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class Fixtures {
    private Fixtures() {
    }

    static String read(String name) throws IOException {
        try (InputStream in = Fixtures.class.getResourceAsStream("/quote/" + name)) {
            if (in == null) {
                throw new IOException("missing fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** 不連網的假來源：依代號回固定 JSON；沒有對應的回 404。 */
    static final class FakeSource implements QuoteSource {
        final java.util.Map<String, String> bySymbol = new java.util.HashMap<>();
        final java.util.List<String> calls = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile boolean offline;

        FakeSource put(String symbol, String fixture) throws IOException {
            bySymbol.put(symbol, read(fixture));
            return this;
        }

        @Override
        public ChartData daily(String symbol, String range) throws IOException {
            calls.add(symbol + "@" + range);
            if (offline) {
                throw new java.net.ConnectException();
            }
            String json = bySymbol.get(symbol);
            if (json == null) {
                return ChartData.parse(read("bad.json"));
            }
            return ChartData.parse(json);
        }
    }
}
