package com.ultimate00s.tripadvisor.member.infrastructure.scheduling;

import com.ultimate00s.tripadvisor.member.domain.RefreshTokenRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 만료된 refresh_token 행을 매일 지운다 (app.refresh-token-cleanup.cron, "-" 이면 끈다).
 * 폐기됐어도 만료 전이면 재사용 감지를 위해 남긴다. 멱등이라 클러스터 잠금은 쓰지 않는다.
 */
@Component
@EnableConfigurationProperties(RefreshTokenCleanupProperties.class)
public class RefreshTokenCleanupScheduler {

    static final int BATCH_SIZE = 1000;

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenCleanupScheduler.class);

    private final RefreshTokenRepository repository;

    public RefreshTokenCleanupScheduler(RefreshTokenRepository repository) {
        this.repository = repository;
    }

    @Scheduled(cron = "${app.refresh-token-cleanup.cron}", zone = "Asia/Seoul")
    public void scheduled() {
        deleteExpired();
    }

    /** 한 번의 DELETE 가 한 트랜잭션이다. 기준 시각은 시작 시 한 번만 정한다. 지운 총 건수를 돌려준다. */
    public int deleteExpired() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int total = 0;
        int deleted;
        do {
            deleted = repository.deleteExpired(now, BATCH_SIZE);
            total += deleted;
        } while (deleted > 0);
        log.info("Deleted {} expired refresh tokens", total);
        return total;
    }
}
