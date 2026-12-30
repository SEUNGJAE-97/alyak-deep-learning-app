package com.github.seungjae97.alyak.alyakapiserver.global.common.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

@RequiredArgsConstructor
public abstract class JDBCRepositoryImpl<T> implements JDBCRepository<T> {

    protected final JdbcTemplate jdbcTemplate;
    protected abstract String getInsertSql();
    protected abstract Object[] getPreparedStatementParams(T entity);

    @Override
    @Transactional
    public void saveAll(List<T> entities) {
        if(entities == null || entities.isEmpty()) return;

        jdbcTemplate.batchUpdate(getInsertSql(), batchSetter(entities));
    }

    /** 저장하고, DB가 만든 ID를 entities와 같은 순서로 반환한다. */
    @Transactional
    public List<Long> saveAllAndReturnIds(List<T> entities) {
        if(entities == null || entities.isEmpty()) return List.of();

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.batchUpdate(
                con -> con.prepareStatement(getInsertSql(), Statement.RETURN_GENERATED_KEYS),
                batchSetter(entities), keyHolder);

        List<Long> ids = keyHolder.getKeyList().stream()
                .map(key -> ((Number) key.values().iterator().next()).longValue())
                .toList();
        if (ids.size() != entities.size()) {
            throw new IllegalStateException("저장한 건수(" + entities.size() + ")와 생성된 ID 수(" + ids.size() + ")가 다릅니다.");
        }
        return ids;
    }

    private BatchPreparedStatementSetter batchSetter(List<T> entities) {
        return new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                Object[] params = getPreparedStatementParams(entities.get(i));
                for (int j = 0; j < params.length; j++) {
                    ps.setObject(j + 1, params[j]);
                }
            }

            @Override
            public int getBatchSize() {
                return entities.size();
            }
        };
    }
}
