package com.diyar.lens;

/**
 * Embedded research model trained from a fixed historical OTCFeed Quotex-labelled
 * EURUSD_otc sandbox replay. This archive estimate is intentionally isolated from
 * CandleModel: OHLC features are not screen-pixel features and the model failed
 * its chronological holdout test.
 */
final class HistoricalOtcModel {
    static final String SYMBOL = "EURUSD_otc";
    static final String DATA_START_UTC = "2026-12-11T00:00:00Z";
    static final String DATA_END_UTC = "2026-12-13T23:59:00Z";
    static final int CANDLES = 3386;
    static final int TRAINING_LABELS = 3244;
    static final int UP_LABELS = 1597;
    static final int DOWN_LABELS = 1647;
    static final int TEST_LABELS = 479;
    static final double TEST_ACCURACY = 0.4968684759916493;
    static final double TEST_BASELINE = 0.5302713987473904;
    static final double TEST_BRIER = 0.2508960022168163;

    // Model JSON produced by the successful 25 Dec 2026 CI training run.
    private static final double[] WEIGHTS = {
        -0.00007722300942204951,
        -0.0012147450620916623,
        -0.09170525044175039,
        -0.01457181129837277,
        0.029693111843196434,
        -0.01751851025844685,
        -0.007737139931067141,
        -0.01578782712989209,
        0.042415430373332695
    };
    private static final double[] MEAN = {
        -0.014282778462803137,
        -0.01587546239210848,
        -0.004750505689480467,
        -0.009058335772089934,
        0.403248444690054,
        0.00021288967745957725,
        -0.028668310727496916,
        -0.009517570900123305
    };
    private static final double[] SCALE = {
        0.5761341347440999,
        0.3966694005638058,
        0.22580790531381945,
        0.5836176104265642,
        0.04970878556808333,
        0.10454461634925034,
        0.33604551277022365,
        0.2936942722008157
    };

    // Exact 8-feature vector for the final 8 completed candles in the archive.
    private static final double[] LAST_ARCHIVE_FEATURES = {
        -1.0,
        -0.6666666666666666,
        -0.21623111191631642,
        -0.18749999999978317,
        0.4072730130182229,
        -0.08869073679442574,
        -0.75,
        -0.5
    };

    private HistoricalOtcModel() {}

    static double probabilityUp() {
        double z = WEIGHTS[0];
        for (int i = 0; i < LAST_ARCHIVE_FEATURES.length; i++) {
            z += WEIGHTS[i + 1] *
                ((LAST_ARCHIVE_FEATURES[i] - MEAN[i]) / SCALE[i]);
        }
        z = Math.max(-25.0, Math.min(25.0, z));
        return 1.0 / (1.0 + Math.exp(-z));
    }

    static String direction() {
        return probabilityUp() >= 0.5 ? "UP" : "DOWN";
    }

    static boolean passedIndependentTest() {
        return TEST_LABELS >= 500 &&
            TEST_ACCURACY > TEST_BASELINE &&
            TEST_BRIER < 0.25;
    }

    static String overlayLabel(boolean arabic) {
        double p = probabilityUp() * 100.0;
        if (arabic) {
            return String.format(java.util.Locale.US,
                "أرشيف قديم فقط • %s • صعود UP • P↑ %.1f%% • اختبار فاشل",
                SYMBOL, p);
        }
        return String.format(java.util.Locale.US,
            "ARCHIVE ONLY • %s • UP • P(up) %.1f%% • TEST FAILED",
            SYMBOL, p);
    }

    static String summary(boolean arabic) {
        double p = probabilityUp() * 100.0;
        if (arabic) {
            return String.format(java.util.Locale.US,
                "الاتجاه التاريخي المحسوب: %s (UP) • احتمال الصعود %.2f%%\n" +
                "البيانات: %s إلى %s UTC • 3,386 شمعة مكتملة • 3,244 نتيجة تدريب (UP 1,597 / DOWN 1,647).\n" +
                "اختبار مستقل زمني: الدقة %.2f%% مقابل خط أساس %.2f%% • Brier %.4f • 479 نتيجة.\n" +
                "الحكم: فشل التأهيل. هذا أرشيف Sandbox ثابت، وليس إشارة حية ولا نموذج شاشة.",
                p >= 50.0 ? "صعود" : "هبوط", p,
                DATA_START_UTC, DATA_END_UTC,
                TEST_ACCURACY * 100.0, TEST_BASELINE * 100.0, TEST_BRIER);
        }
        return String.format(java.util.Locale.US,
            "Historical direction: %s • P(up) %.2f%%\n" +
            "Dataset: %s to %s UTC • 3,386 complete candles • 3,244 labels (UP 1,597 / DOWN 1,647).\n" +
            "Chronological holdout: accuracy %.2f%% vs baseline %.2f%% • Brier %.4f • n=479.\n" +
            "Qualification: FAILED. Fixed sandbox archive, not live and not compatible with screen model.",
            direction(), p, DATA_START_UTC, DATA_END_UTC,
            TEST_ACCURACY * 100.0, TEST_BASELINE * 100.0, TEST_BRIER);
    }
}
