package com.gathin.weatherstation;

/**
 * A colour theme for the station's chrome: the background wash, the blue panel and the crawl. The logo, title
 * bars and accents stay the same across themes, the way a real channel keeps its brand while reskinning the set, so
 * only the cool structural hues change and the look stays coherent.
 */
final class Theme {
    static final String[] KEYS = {"classic", "midnight", "sunset", "teal"};

    final String key, label;
    final int bgTop, bgMid, bgBot, stripe;
    final int panelTop, panelBot, panelBorder, panelInner, fade;
    final int crawlTop, crawlBot;

    private Theme(String key, String label, int bgTop, int bgMid, int bgBot, int stripe, int panelTop, int panelBot,
                 int panelBorder, int panelInner, int fade, int crawlTop, int crawlBot) {
        this.key = key;
        this.label = label;
        this.bgTop = bgTop;
        this.bgMid = bgMid;
        this.bgBot = bgBot;
        this.stripe = stripe;
        this.panelTop = panelTop;
        this.panelBot = panelBot;
        this.panelBorder = panelBorder;
        this.panelInner = panelInner;
        this.fade = fade;
        this.crawlTop = crawlTop;
        this.crawlBot = crawlBot;
    }

    static Theme of(String key) {
        switch (key == null ? "" : key) {
            case "midnight":
                return new Theme("midnight", "Midnight", 0xFF05070F, 0xFF0E1630, 0xFF05070F, 0x0AFFFFFF,
                        0xFF16203D, 0xFF080C1C, 0xFF4E6AA8, 0x40FFFFFF, 0xFF0E1630, 0xFF04060E, 0xFF0C1428);
            case "sunset":
                return new Theme("sunset", "Sunset", 0xFF2A0B4A, 0xFF5B1E86, 0xFF1F0738, 0x12FFD6F0,
                        0xFF4A2173, 0xFF270C47, 0xFFC79BFF, 0x55FFFFFF, 0xFF3A1560, 0xFF16052B, 0xFF270C47);
            case "teal":
                return new Theme("teal", "Teal", 0xFF042A2A, 0xFF0C5A54, 0xFF03201F, 0x10CFFFF0,
                        0xFF0B4A46, 0xFF052F2C, 0xFF5FD6C8, 0x55FFFFFF, 0xFF0E3B38, 0xFF031C1B, 0xFF05302D);
            default:
                return new Theme("classic", "Classic Blue", 0xFF06134A, 0xFF1A3FA6, 0xFF0B2470, 0x0DFFFFFF,
                        0xFF1446A8, 0xFF0A2366, 0xFF7FB2FF, 0x66FFFFFF, 0xFF0E2D78, 0xFF04103A, 0xFF0B1F5C);
        }
    }
}
