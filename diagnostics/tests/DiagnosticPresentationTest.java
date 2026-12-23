package local.kontur.diagnostics;

public final class DiagnosticPresentationTest {
    public static void main(String[] args) {
        java.util.Set<String> messages = new java.util.HashSet<>();
        for (DiagnosticPresentation.ServiceFailure failure : DiagnosticPresentation.ServiceFailure.values()) {
            String message = DiagnosticPresentation.serviceError(failure).getMessage();
            if (!message.contains(failure.label) || !messages.add(message))
                throw new AssertionError("Failure reason not distinct");
        }
        if (!DiagnosticPresentation.settingsStatus(true, false).contains("полный снимок"))
            throw new AssertionError("Missing complete status");
        if (!DiagnosticPresentation.settingsStatus(false, true).contains("частичный снимок"))
            throw new AssertionError("Missing partial status");
        if (!DiagnosticPresentation.settingsStatus(false, false).contains("снимок не получен"))
            throw new AssertionError("Missing no-data status");
        if (!DiagnosticPresentation.settingsStatus(true, true).contains("полный снимок"))
            throw new AssertionError("Successful read must take precedence");
        System.out.println("Diagnostic presentation: five distinct outcomes; three snapshot states OK.");
    }
}
