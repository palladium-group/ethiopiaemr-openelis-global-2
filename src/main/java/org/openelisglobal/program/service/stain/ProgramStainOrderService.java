package org.openelisglobal.program.service.stain;

import java.util.List;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder;

public interface ProgramStainOrderService extends BaseObjectService<ProgramStainOrder, Integer> {

    /** Oldest first. */
    List<ProgramStainOrder> getBySampleId(String sampleId);

    boolean existsByOrderUuid(String orderUuid);

    /** Cancelled orders whose void must be checked again in OpenMRS. */
    List<ProgramStainOrder> getCancelledAwaitingCheck();
}
