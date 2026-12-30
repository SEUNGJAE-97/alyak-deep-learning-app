package com.github.seungjae97.alyak.alyakapiserver.domain.pill.service;

import com.github.seungjae97.alyak.alyakapiserver.domain.pill.entity.Pill;
import com.github.seungjae97.alyak.alyakapiserver.domain.pill.entity.PillAppearance;
import com.github.seungjae97.alyak.alyakapiserver.domain.pill.repository.PillAppearanceRepositoryImpl;
import com.github.seungjae97.alyak.alyakapiserver.domain.pill.repository.PillRepositoryImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
@RequiredArgsConstructor
public class PillBatchWriter {

    private final PillRepositoryImpl pillRepository;
    private final PillAppearanceRepositoryImpl pillAppearanceRepository;

    /**
     * pill과 pill_appearance를 한 트랜잭션으로 저장한다. 하나라도 실패하면 둘 다 롤백된다.
     * 두 목록은 같은 순서여야 한다. (pills[i]의 외형이 appearances[i])
     */
    @Transactional
    public void write(List<Pill> pills, List<PillAppearance> appearances) {
        // 1. 크기가 다르면 에러
        if (pills.size() != appearances.size()) {
            throw new IllegalArgumentException("pill과 appearance 불일치.");
        }
        // 2. pill 테이블부터 채우고, DB에 저장된 기본 키 값을 리스트에 저장
        List<Long> ids = pillRepository.saveAllAndReturnIds(pills);
        //3. appearance의 id값이 비어있으니까 ids에서 하나씩 뺴와서 저장
        for (int i = 0; i < ids.size(); i++) {
            appearances.get(i).assignPillId(ids.get(i));
        }
        //4. appearacne저장
        pillAppearanceRepository.saveAll(appearances);
    }
}
