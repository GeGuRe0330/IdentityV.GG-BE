package gg.identityv.common.security;

/** 요청을 보낸 사용자. 로그인 방식과 무관하게 도메인 코드가 쓰는 최소 정보다. */
public record CurrentUser(Long id, Role role) {

    public enum Role {
        USER, ADMIN
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
