package org.openelisglobal.program.service.stain;

import org.openelisglobal.common.log.LogEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every minute, makes sure recently cancelled special stains are still voided
 * in OpenMRS.
 */
@Component
public class SpecialStainCancelCheckJob {

    @Autowired
    private SpecialStainOrderService specialStainOrderService;

    @Scheduled(initialDelay = 60
            * 1000, fixedDelayString = "${org.openelisglobal.openmrs.specialStain.cancelCheckIntervalMs:60000}")
    public void run() {
        try {
            specialStainOrderService.recheckCancelled();
        } catch (RuntimeException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "run",
                    "Checking cancelled special stains failed: " + e.getMessage());
        }
    }
}
