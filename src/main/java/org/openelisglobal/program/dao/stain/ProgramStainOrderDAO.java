package org.openelisglobal.program.dao.stain;

import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder;

public interface ProgramStainOrderDAO extends BaseDAO<ProgramStainOrder, Integer> {

    /** Oldest first. */
    List<ProgramStainOrder> getBySampleId(String sampleId);

    boolean existsByOrderUuid(String orderUuid);

    /** Cancelled orders whose void must be checked again in OpenMRS. */
    List<ProgramStainOrder> getCancelledAwaitingCheck();
}
