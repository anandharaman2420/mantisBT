package com.mantis.repo;

import com.mantis.domain.DashboardShare;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface DashboardShareRepository extends JpaRepository<DashboardShare, Long> {
    @EntityGraph(attributePaths = {"user", "dashboard"})
    List<DashboardShare> findByDashboardId(Long dashboardId);
    void deleteByDashboardId(Long dashboardId);
    void deleteByUserId(Long userId);
}
