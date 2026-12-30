package com.github.seungjae97.alyak.alyakapiserver.lock;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 테스트에서 Redis의 시간을 앞당기고, "확인"과 "실행" 사이에 다른 요청을 끼워 넣는다.
 * 실제로 30초를 기다리는 대신 남은 시간을 줄여서 시간이 지난 것처럼 만든다.
 */
class LockTestRedis {

    private static final String LOCK_KEY_PATTERN = "lock:image:*";

    /** 테스트가 직접 쓰는 템플릿. 끼워 넣기의 영향을 받지 않는다. */
    private final StringRedisTemplate redis;
    private Runnable interruption;

    LockTestRedis(StringRedisTemplate redis) {
        this.redis = redis;
    }

    void clear() {
        interruption = null;
        redis.delete(lockKeys());
    }

    /** seconds초가 지난 것처럼 모든 락의 남은 시간을 줄인다. */
    void elapse(int seconds) {
        for (String key : lockKeys()) {
            Long remaining = redis.getExpire(key, TimeUnit.MILLISECONDS);
            if (remaining == null || remaining < 0) continue;   // 만료 시간이 없거나 이미 사라진 키
            long next = remaining - seconds * 1000L;
            if (next <= 0) {
                redis.delete(key);
            } else {
                redis.expire(key, Duration.ofMillis(next));
            }
        }
    }

    void expireNow(Long imageId) {
        redis.delete(keyOf(imageId));
    }

    void setRemainingSeconds(Long imageId, int seconds) {
        redis.expire(keyOf(imageId), Duration.ofSeconds(seconds));
    }

    long remainingMillis(Long imageId) {
        return redis.getExpire(keyOf(imageId), TimeUnit.MILLISECONDS);
    }

    /** 앱이 락의 주인을 조회(GET)한 직후, 다음 명령을 보내기 전에 실행할 일을 예약한다. */
    void betweenCheckAndAction(Runnable interruption) {
        this.interruption = interruption;
    }

    /** 확인과 실행이 한 번에 처리되면(Lua 등) 끼어들 틈이 없다. 그때는 그 일이 직후에 일어난 것으로 본다. */
    void runIfNotInterrupted() {
        interrupt();
    }

    private void interrupt() {
        if (interruption == null) return;
        Runnable now = interruption;
        interruption = null;
        now.run();
    }

    private Set<String> lockKeys() {
        return redis.keys(LOCK_KEY_PATTERN);
    }

    private static String keyOf(Long imageId) {
        return "lock:image:" + imageId;
    }

    @TestConfiguration
    static class Config {

        @Bean
        LettuceConnectionFactory lockTestConnectionFactory() {
            RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(
                    System.getenv().getOrDefault("REDIS_HOST", "localhost"),
                    Integer.parseInt(System.getenv().getOrDefault("REDIS_PORT", "6379")));
            config.setDatabase(15);
            return new LettuceConnectionFactory(config);
        }

        @Bean
        LockTestRedis lockTestRedis(LettuceConnectionFactory connectionFactory) {
            return new LockTestRedis(new StringRedisTemplate(connectionFactory));
        }

        /** 앱 코드가 주입받는 템플릿. get()이 끝난 직후 예약된 일을 실행한다. */
        @Bean
        StringRedisTemplate stringRedisTemplate(LettuceConnectionFactory connectionFactory, LockTestRedis lockTestRedis) {
            return new StringRedisTemplate(connectionFactory) {
                @Override
                @SuppressWarnings("unchecked")
                public ValueOperations<String, String> opsForValue() {
                    ValueOperations<String, String> origin = super.opsForValue();
                    return (ValueOperations<String, String>) Proxy.newProxyInstance(
                            getClass().getClassLoader(), new Class<?>[]{ValueOperations.class}, (proxy, method, args) -> {
                                try {
                                    Object result = method.invoke(origin, args);
                                    if (method.getName().equals("get")) lockTestRedis.interrupt();
                                    return result;
                                } catch (InvocationTargetException e) {
                                    throw e.getCause();
                                }
                            });
                }
            };
        }
    }
}
