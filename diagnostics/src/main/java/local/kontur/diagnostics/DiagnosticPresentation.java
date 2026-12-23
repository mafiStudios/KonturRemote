package local.kontur.diagnostics;

import java.io.IOException;

/** Presentation only: does not change validation or transport. */
final class DiagnosticPresentation {
    enum ServiceFailure {
        FORMAT("формат ответа"),
        STATE("состояние ответа"),
        ORDER("последовательность ответа"),
        ASSOCIATION("соответствие ответа"),
        INTEGRITY("контрольная сумма ответа");
        final String label;
        ServiceFailure(String label) { this.label = label; }
    }

    private DiagnosticPresentation() {}

    static IOException serviceError(ServiceFailure kind) {
        return new IOException("Служебный ответ PA не прошёл проверку: " + kind.label + ".");
    }

    static String settingsStatus(boolean complete, boolean partial) {
        if (complete) return "Итог чтения основных настроек: полный снимок получен.";
        if (partial) return "Итог чтения основных настроек: частичный снимок; чтение не завершилось.";
        return "Итог чтения основных настроек: снимок не получен.";
    }
}
