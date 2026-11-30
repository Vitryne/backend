package com.vitryne.api.auth.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class RefreshTokenCleanupJob {

    private final RefreshTokenService refreshTokenService;

    @Scheduled(
            fixedDelayString = "${vitryne.auth.refresh-cleanup.interval:PT6H}",
            initialDelayString = "${vitryne.auth.refresh-cleanup.interval:PT6H}"
    )
    public void run() {
        int removed = refreshTokenService.purgeExpired();
        if (removed > 0) {
            log.info("Refresh tokens vencidos removidos: {}", removed);
        }
    }
}
