package org.openelisglobal.program.service;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.openelisglobal.analysis.valueholder.Analysis;

public class ProgramSignOutGuardTest {

    @Test
    public void allowsSignOutWhenAnAnalysisWasFinalized() {
        List<Analysis> finalized = new ArrayList<>();
        finalized.add(new Analysis());

        ProgramSignOutGuard.requireFinalizedAnalyses(finalized, "DEV01CYTO26000000002");
    }

    @Test
    public void stopsSignOutWhenNoAnalysisWasFinalized() {
        try {
            ProgramSignOutGuard.requireFinalizedAnalyses(new ArrayList<>(), "DEV01CYTO26000000002");
            fail("expected IllegalStateException");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("DEV01CYTO26000000002"));
        }
    }

    @Test
    public void stopsSignOutWhenListIsNull() {
        try {
            ProgramSignOutGuard.requireFinalizedAnalyses(null, "DEV01HEME26000000001");
            fail("expected IllegalStateException");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("DEV01HEME26000000001"));
        }
    }
}
