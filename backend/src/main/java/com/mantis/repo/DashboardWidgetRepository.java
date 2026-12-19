package com.mantis.repo;

import com.mantis.domain.DashboardWidget;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface DashboardWidgetRepository extends JpaRepository<DashboardWidget, Long> {
    List<DashboardWidget> findByDashboardIdOrderByPositionAscIdAsc(Long dashboardId);
    void deleteByDashboardId(Long dashboardId);
}
