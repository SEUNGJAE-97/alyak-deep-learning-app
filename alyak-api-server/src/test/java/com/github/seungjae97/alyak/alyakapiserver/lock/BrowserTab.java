package com.github.seungjae97.alyak.alyakapiserver.lock;

import com.github.seungjae97.alyak.alyakapiserver.domain.auth.dto.UserDetailsImpl;
import com.github.seungjae97.alyak.alyakapiserver.domain.labeling.entity.DataStatus;
import com.github.seungjae97.alyak.alyakapiserver.domain.user.entity.User;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 관리자 페이지를 연 브라우저 탭 하나. Dashboard.tsx와 같은 요청을 보내고 HTTP 상태 코드를 돌려준다.
 *
 * 탭을 구분하기 위해 아래 두 헤더를 사용한다. 서버가 쓰지 않으면 아무 영향이 없다.
 * - X-Tab-Id     : 탭마다 다른 값. 모든 요청에 보낸다.
 * - X-Lock-Token : 서버가 락 획득 응답에 이 헤더를 주면, 이후 요청에 그대로 돌려보낸다.
 */
class BrowserTab {

    private static final String LOCK_URL = "/api/admin/labeling/images/{id}/lock";
    private static final String ITEM_URL = "/api/admin/labeling/items/{id}";
    private static final String TAB_ID = "X-Tab-Id";
    private static final String LOCK_TOKEN = "X-Lock-Token";

    private final MockMvc mockMvc;
    private final String tabId;
    private String lockToken;

    BrowserTab(Long userId, Object exceptionHandler, Object... controllers) {
        this(MockMvcBuilders.standaloneSetup(controllers)
                .setControllerAdvice(exceptionHandler)
                .setCustomArgumentResolvers(new LoginUserResolver(userId))
                .build(), UUID.randomUUID().toString(), null);
    }

    private BrowserTab(MockMvc mockMvc, String tabId, String lockToken) {
        this.mockMvc = mockMvc;
        this.tabId = tabId;
        this.lockToken = lockToken;
    }

    /** 지금 상태의 같은 탭. 이후 새 락을 얻어도 이 객체는 이전 토큰을 그대로 갖고 있다. */
    BrowserTab snapshot() {
        return new BrowserTab(mockMvc, tabId, lockToken);
    }

    /** 이미지를 선택한다 → 락 획득 */
    int openImage(Long imageId) {
        MockHttpServletResponse response = send(post(LOCK_URL, imageId));
        if (response.getStatus() == 200) {
            lockToken = response.getHeader(LOCK_TOKEN);
        }
        return response.getStatus();
    }

    /** 다른 이미지로 이동한다 → 락 해제 */
    int leaveImage(Long imageId) {
        return send(delete(LOCK_URL, imageId)).getStatus();
    }

    /** 주기적으로 락을 연장한다 */
    int heartbeat(Long imageId) {
        return send(put(LOCK_URL, imageId)).getStatus();
    }

    int saveBox(Long imageId, String xMin) {
        return send(put(ITEM_URL + "/boxes", imageId).contentType(MediaType.APPLICATION_JSON).content("""
                {"boxes": [{"boxIndex": 0, "xMin": %s, "yMin": 0.1, "xMax": 0.9, "yMax": 0.9}]}
                """.formatted(xMin))).getStatus();
    }

    int approve(Long imageId) {
        return send(post(ITEM_URL + "/approve", imageId)).getStatus();
    }

    int reject(Long imageId) {
        return send(post(ITEM_URL + "/reject", imageId)).getStatus();
    }

    int bulkChangeStatus(Long imageId, DataStatus status) {
        return send(patch("/api/admin/labeling/items/bulk/status").contentType(MediaType.APPLICATION_JSON).content("""
                {"ids": [%d], "status": "%s"}
                """.formatted(imageId, status))).getStatus();
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) {
        request.header(TAB_ID, tabId);
        if (lockToken != null) {
            request.header(LOCK_TOKEN, lockToken);
        }
        try {
            return mockMvc.perform(request).andReturn().getResponse();
        } catch (Exception e) {
            throw new IllegalStateException("요청 실패", e);
        }
    }

    /** 로그인한 사용자를 @AuthenticationPrincipal에 넣어준다. */
    private record LoginUserResolver(Long userId) implements HandlerMethodArgumentResolver {
        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                      NativeWebRequest request, WebDataBinderFactory binderFactory) {
            return new UserDetailsImpl(User.builder().userId(userId).email("user" + userId).name("user" + userId).build());
        }
    }
}
