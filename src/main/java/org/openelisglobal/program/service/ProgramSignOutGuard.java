package org.openelisglobal.program.service;

import java.util.List;
import org.openelisglobal.analysis.valueholder.Analysis;

/**
 * Guards program-case sign-out (pathology, cytology, hematopathology) against
 * completing a case without finalizing any analysis. Such a case would be
 * marked finished and its referring Task completed with a link to a
 * DiagnosticReport that is never sent, so the result silently never reaches the
 * ordering system.
 */
public final class ProgramSignOutGuard {

    private ProgramSignOutGuard() {
    }

    public static void requireFinalizedAnalyses(List<Analysis> finalizedAnalyses, String accessionNumber) {
        if (finalizedAnalyses == null || finalizedAnalyses.isEmpty()) {
            throw new IllegalStateException("No analysis could be finalized for case " + accessionNumber
                    + "; sign-out stopped so the order is not completed without a result");
        }
    }
}
