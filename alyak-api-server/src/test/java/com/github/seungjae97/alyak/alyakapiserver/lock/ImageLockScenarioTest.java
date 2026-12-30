package com.github.seungjae97.alyak.alyakapiserver.lock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.seungjae97.alyak.alyakapiserver.domain.admin.controller.AdminLabelingController;
import com.github.seungjae97.alyak.alyakapiserver.domain.labeling.entity.DataStatus;
import com.github.seungjae97.alyak.alyakapiserver.domain.labeling.entity.PillImageData;
import com.github.seungjae97.alyak.alyakapiserver.domain.labeling.service.LabelingImageStorageService;
import com.github.seungjae97.alyak.alyakapiserver.domain.labeling.service.LabelingServiceImpl;
import com.github.seungjae97.alyak.alyakapiserver.domain.training.controller.ImageLockController;
import com.github.seungjae97.alyak.alyakapiserver.domain.training.service.ImageLockServiceImpl;
import com.github.seungjae97.alyak.alyakapiserver.global.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import support.RepositoryTestBase;
import support.RepositoryTestFixtures;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 이미지 편집 락이 지켜져야 하는 9가지 상황. (0번은 정상 흐름)
 *
 * 브라우저가 보내는 HTTP 요청을 그대로 흉내 내므로, 서비스 메서드의 이름이나 파라미터를 바꿔도 이 테스트는 고칠 필요가 없다.
 * 실제 Redis가 필요하다. (localhost:6379, 앱이 쓰는 0번이 아닌 15번 DB를 사용)
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Import({ImageLockController.class, ImageLockServiceImpl.class, AdminLabelingController.class, LabelingServiceImpl.class,
        GlobalExceptionHandler.class, ObjectMapper.class, LockTestRedis.Config.class})
class ImageLockScenarioTest extends RepositoryTestBase {

    /**
     * 프론트가 락 연장을 요청하는 주기(초).
     * Dashboard.tsx의 setInterval 값과 반드시 같아야 한다. 프론트를 고치면 여기도 함께 바꾼다.
     */
    private static final int HEARTBEAT_SECONDS = 120;

    /** 브라우저가 그냥 닫혔을 때, 이 시간 안에는 다른 사람이 편집할 수 있어야 한다. */
    private static final int MAX_ABANDONED_SECONDS = 60;

    @Autowired private ImageLockController lockController;
    @Autowired private AdminLabelingController labelingController;
    @Autowired private GlobalExceptionHandler exceptionHandler;
    @Autowired private LockTestRedis redis;
    @MockitoBean private LabelingImageStorageService labelingImageStorageService;

    private Long imageId;
    private BrowserTab a;
    private BrowserTab b;
    private Long userA;

    @BeforeEach
    void setUp() {
        redis.clear();
        userA = saveUser("a");
        a = openTab(userA);
        b = openTab(saveUser("b"));
        PillImageData image = RepositoryTestFixtures.pillImageData("/uploads/lock-test.jpg");
        entityManager.persist(image);
        flushAndClear();
        imageId = image.getId();
    }

    @AfterEach
    void tearDown() {
        redis.clear();
    }

    @Test
    @Order(0)
    @DisplayName("0. 정상 흐름: 락을 가진 사람은 저장할 수 있고, 해제하면 다른 사람이 편집할 수 있다")
    void normalFlow() {
        assertThat(a.openImage(imageId)).isEqualTo(200);
        assertThat(b.openImage(imageId)).as("A가 편집 중이면 B는 거부된다").isEqualTo(409);
        assertThat(a.saveBox(imageId, "0.1")).isEqualTo(200);
        assertThat(savedXMin()).isEqualTo("0.1");

        a.leaveImage(imageId);

        assertThat(b.openImage(imageId)).isEqualTo(200);
        assertThat(b.saveBox(imageId, "0.2")).isEqualTo(200);
        assertThat(savedXMin()).isEqualTo("0.2");
    }

    @Test
    @Order(1)
    @DisplayName("1. A가 화면을 켜 두고 5분 동안 편집하는 내내, B는 락을 얻을 수 없다")
    void lockIsKeptWhileEditing() {
        a.openImage(imageId);

        for (int second = 1; second <= 300; second++) {
            redis.elapse(1);
            if (second % HEARTBEAT_SECONDS == 0) {
                a.heartbeat(imageId);
            }
            if (second % 5 == 0) {
                assertThat(b.openImage(imageId)).as("A가 편집한 지 %d초에 B가 락을 요청", second).isEqualTo(409);
            }
        }
    }

    @Test
    @Order(2)
    @DisplayName("2. 락을 잃은 A의 저장은 거부되고, B가 저장한 내용이 유지된다")
    void saveWithoutLockIsRejected() {
        a.openImage(imageId);
        redis.expireNow(imageId);
        assertThat(b.openImage(imageId)).isEqualTo(200);
        assertThat(b.saveBox(imageId, "0.2")).isEqualTo(200);

        int status = a.saveBox(imageId, "0.1");

        assertThat(savedXMin()).as("DB에 남은 값").isEqualTo("0.2");
        assertThat(status).as("A에게 저장 실패를 알려야 한다").isEqualTo(409);
    }

    @Test
    @Order(3)
    @DisplayName("3. A가 편집 중인 이미지는 B의 일괄 변경, 승인, 반려로 상태가 바뀌지 않는다")
    void statusIsNotChangedWhileSomeoneIsEditing() {
        a.openImage(imageId);

        b.bulkChangeStatus(imageId, DataStatus.TRASH);
        assertThat(savedStatus()).as("일괄 변경 후").isEqualTo(DataStatus.INBOX);

        b.approve(imageId);
        assertThat(savedStatus()).as("승인 후").isEqualTo(DataStatus.INBOX);

        b.reject(imageId);
        assertThat(savedStatus()).as("반려 후").isEqualTo(DataStatus.INBOX);
    }

    @Test
    @Order(4)
    @DisplayName("4. 락을 잃은 A가 연장을 요청하면 실패로 응답한다")
    void heartbeatWithoutLockFails() {
        a.openImage(imageId);
        assertThat(a.heartbeat(imageId)).as("락이 있을 때").isEqualTo(200);

        redis.expireNow(imageId);
        assertThat(b.openImage(imageId)).isEqualTo(200);

        assertThat(a.heartbeat(imageId)).as("락을 잃었을 때").isEqualTo(409);
    }

    @Test
    @Order(5)
    @DisplayName("5. 같은 계정의 두 번째 탭이 나가도, 첫 번째 탭의 락은 유지된다")
    void otherTabOfSameUserDoesNotReleaseLock() {
        a.openImage(imageId);
        BrowserTab secondTab = openTab(userA);
        assertThat(secondTab.openImage(imageId)).as("첫 번째 탭이 편집 중").isEqualTo(409);

        secondTab.leaveImage(imageId);

        assertThat(b.openImage(imageId)).as("첫 번째 탭이 아직 편집 중").isEqualTo(409);
        assertThat(a.saveBox(imageId, "0.1")).isEqualTo(200);
    }

    @Test
    @Order(6)
    @DisplayName("6. 화면이 갱신돼 새 락 요청이 이전 해제보다 먼저 도착해도, 새 락을 얻고 유지한다")
    void reopenBeforeReleaseArrives() {
        a.openImage(imageId);
        BrowserTab beforeRefresh = a.snapshot();   // 이전 화면이 보낸 해제 요청이 늦게 도착하는 상황

        assertThat(a.openImage(imageId)).as("같은 탭에서 다시 요청").isEqualTo(200);
        beforeRefresh.leaveImage(imageId);

        assertThat(b.openImage(imageId)).as("A가 새 락으로 편집 중").isEqualTo(409);
        assertThat(a.saveBox(imageId, "0.1")).isEqualTo(200);
    }

    @Test
    @Order(7)
    @DisplayName("7. 해제 요청 없이 브라우저가 닫혀도, 60초 안에는 다른 사람이 편집할 수 있다")
    void abandonedLockExpires() {
        a.openImage(imageId);
        assertThat(b.openImage(imageId)).isEqualTo(409);

        redis.elapse(MAX_ABANDONED_SECONDS);

        assertThat(b.openImage(imageId)).isEqualTo(200);
    }

    @Test
    @Order(8)
    @DisplayName("8. A가 해제하는 순간 락이 만료되고 B가 얻어도, B의 락은 지워지지 않는다")
    void releaseDoesNotDeleteOthersLock() {
        a.openImage(imageId);
        redis.betweenCheckAndAction(() -> {
            redis.expireNow(imageId);
            assertThat(b.openImage(imageId)).isEqualTo(200);
        });

        a.leaveImage(imageId);
        redis.runIfNotInterrupted();

        assertThat(b.saveBox(imageId, "0.2")).as("B는 여전히 락의 주인").isEqualTo(200);
        assertThat(openTab(saveUser("c")).openImage(imageId)).as("B가 편집 중이면 C는 거부된다").isEqualTo(409);
    }

    @Test
    @Order(9)
    @DisplayName("9. A가 연장하는 순간 락이 만료되고 B가 얻어도, B의 락 시간은 늘어나지 않는다")
    void heartbeatDoesNotExtendOthersLock() {
        a.openImage(imageId);
        redis.betweenCheckAndAction(() -> {
            redis.expireNow(imageId);
            assertThat(b.openImage(imageId)).isEqualTo(200);
            redis.setRemainingSeconds(imageId, 5);
        });

        a.heartbeat(imageId);
        redis.runIfNotInterrupted();

        assertThat(redis.remainingMillis(imageId)).as("B의 락에 남은 시간(ms)").isBetween(1L, 5_000L);
    }

    private BrowserTab openTab(Long userId) {
        return new BrowserTab(userId, exceptionHandler, lockController, labelingController);
    }

    private Long saveUser(String suffix) {
        var user = RepositoryTestFixtures.user(suffix);
        entityManager.persist(user);
        entityManager.flush();
        return user.getUserId();
    }

    private String savedXMin() {
        flushAndClear();
        return entityManager.find(PillImageData.class, imageId).getBoxes().get(0).getXMin()
                .stripTrailingZeros().toPlainString();
    }

    private DataStatus savedStatus() {
        flushAndClear();
        return entityManager.find(PillImageData.class, imageId).getStatus();
    }
}
