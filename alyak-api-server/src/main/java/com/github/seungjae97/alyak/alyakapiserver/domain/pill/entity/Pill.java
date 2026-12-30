package com.github.seungjae97.alyak.alyakapiserver.domain.pill.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Getter
@Table(name = "pill", indexes = @Index(name = "idx_pill_item_seq", columnList = "item_seq"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
public class Pill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "pill_id")
    private Long id;

    /** 식약처 품목일련번호. 용량이 다른 알약이 같은 번호를 쓰기도 해서 유니크하지 않다. */
    @Column(name = "item_seq", nullable = false)
    private Long itemSeq;

    @Column(name = "pill_name")
    private String pillName;

    @Column(name = "pill_description", columnDefinition = "TEXT")
    @Lob
    private String pillDescription;

    @Column(name = "user_method", columnDefinition = "TEXT")
    @Lob
    private String userMethod;

    @Column(name = "pill_efficacy", columnDefinition = "TEXT")
    @Lob
    private String pillEfficacy;

    @Column(name = "pill_warn", columnDefinition = "TEXT")
    @Lob
    private String pillWarn;

    @Column(name = "pill_caution", columnDefinition = "TEXT")
    @Lob
    private String pillCaution;

    @Column(name = "pill_interactive", columnDefinition = "TEXT")
    @Lob
    private String pillInteractive;

    @Column(name = "pill_adverse_reaction", columnDefinition = "TEXT")
    @Lob
    private String pillAdverseReaction;

    @Column(name = "pill_manufacturer")
    private String pillManufacturer;

    @Column(name = "pill_img")
    private String pillImg;

    @Column(name = "pill_ingredient")
    private String pillIngredient;

    /** e약은요 API에서 받은 상세정보를 반영한다. API에 없는(null) 항목은 기존 값을 유지한다. */
    public void updateDetail(Pill detail) {
        this.pillDescription = orElse(detail.pillDescription, this.pillDescription);
        this.userMethod = orElse(detail.userMethod, this.userMethod);
        this.pillEfficacy = orElse(detail.pillEfficacy, this.pillEfficacy);
        this.pillWarn = orElse(detail.pillWarn, this.pillWarn);
        this.pillCaution = orElse(detail.pillCaution, this.pillCaution);
        this.pillInteractive = orElse(detail.pillInteractive, this.pillInteractive);
        this.pillAdverseReaction = orElse(detail.pillAdverseReaction, this.pillAdverseReaction);
        this.pillManufacturer = orElse(detail.pillManufacturer, this.pillManufacturer);
    }

    /** 이름과 이미지는 알약마다 다르므로, 품목일련번호를 혼자 쓰는 알약에만 반영한다. */
    public void updateNameAndImage(Pill detail) {
        this.pillName = orElse(detail.pillName, this.pillName);
        this.pillImg = orElse(detail.pillImg, this.pillImg);
    }

    private static String orElse(String value, String current) {
        return value != null ? value : current;
    }
}
