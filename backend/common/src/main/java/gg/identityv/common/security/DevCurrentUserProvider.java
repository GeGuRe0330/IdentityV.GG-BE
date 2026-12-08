package gg.identityv.common.security;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 로그인(구글 OAuth)이 생기기 전까지 쓰는 개발용 고정 관리자.
 * dev 프로필에만 있으므로, 로그인 없는 API가 운영에 뜨지 않는다(prod는 이 빈이 없어 시작에 실패한다).
 */
@Component
@Profile("dev & !prod")
public class DevCurrentUserProvider implements CurrentUserProvider {

    private static final CurrentUser DEV_ADMIN = new CurrentUser(1L, CurrentUser.Role.ADMIN);

    @Override
    public CurrentUser current() {
        return DEV_ADMIN;
    }
}
