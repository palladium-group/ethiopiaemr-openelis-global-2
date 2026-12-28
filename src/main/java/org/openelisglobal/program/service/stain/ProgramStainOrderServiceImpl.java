package org.openelisglobal.program.service.stain;

import java.util.List;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.program.dao.stain.ProgramStainOrderDAO;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProgramStainOrderServiceImpl extends AuditableBaseObjectServiceImpl<ProgramStainOrder, Integer>
        implements ProgramStainOrderService {

    @Autowired
    protected ProgramStainOrderDAO baseObjectDAO;

    ProgramStainOrderServiceImpl() {
        super(ProgramStainOrder.class);
    }

    @Override
    protected ProgramStainOrderDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProgramStainOrder> getBySampleId(String sampleId) {
        return baseObjectDAO.getBySampleId(sampleId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsByOrderUuid(String orderUuid) {
        return baseObjectDAO.existsByOrderUuid(orderUuid);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProgramStainOrder> getCancelledAwaitingCheck() {
        return baseObjectDAO.getCancelledAwaitingCheck();
    }
}
