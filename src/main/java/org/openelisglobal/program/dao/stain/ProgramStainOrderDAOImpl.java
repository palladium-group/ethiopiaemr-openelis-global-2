package org.openelisglobal.program.dao.stain;

import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.program.valueholder.stain.ProgramStainOrder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class ProgramStainOrderDAOImpl extends BaseDAOImpl<ProgramStainOrder, Integer> implements ProgramStainOrderDAO {

    ProgramStainOrderDAOImpl() {
        super(ProgramStainOrder.class);
    }

    @Override
    public List<ProgramStainOrder> getBySampleId(String sampleId) {
        Query<ProgramStainOrder> query = entityManager.unwrap(Session.class).createQuery(
                "from ProgramStainOrder o where o.sample.id = :sampleId order by o.id", ProgramStainOrder.class);
        query.setParameter("sampleId", Integer.parseInt(sampleId));
        return query.list();
    }

    @Override
    public boolean existsByOrderUuid(String orderUuid) {
        Query<Long> query = entityManager.unwrap(Session.class)
                .createQuery("select count(o) from ProgramStainOrder o where o.orderUuid = :orderUuid", Long.class);
        query.setParameter("orderUuid", orderUuid);
        return query.uniqueResult() > 0;
    }

    @Override
    public List<ProgramStainOrder> getCancelledAwaitingCheck() {
        // A literal: Hibernate binds an enum parameter here as bytea.
        Query<ProgramStainOrder> query = entityManager.unwrap(Session.class).createQuery(
                "from ProgramStainOrder o where o.status = 'CANCELLED' and o.cancelCheckUntil is not null order by o.id",
                ProgramStainOrder.class);
        return query.list();
    }
}
