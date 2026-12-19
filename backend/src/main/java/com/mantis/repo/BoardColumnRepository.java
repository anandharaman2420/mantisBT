package com.mantis.repo;

import com.mantis.domain.BoardColumn;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface BoardColumnRepository extends JpaRepository<BoardColumn, Long> {
    List<BoardColumn> findByProjectIdOrderByBoardTypeAscPositionAscIdAsc(Long projectId);
    List<BoardColumn> findByProjectIdAndBoardTypeAndUserIdIsNullOrderByPositionAscIdAsc(Long projectId, String boardType);
    List<BoardColumn> findByProjectIdAndBoardTypeAndUserIdOrderByPositionAscIdAsc(Long projectId, String boardType, Long userId);
    void deleteByProjectId(Long projectId);
}
