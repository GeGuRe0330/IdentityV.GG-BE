---
name: 버그 (Bug)
about: 동작하지 않거나 잘못 동작하는 것
title: "[bug] "
labels: bug
---

## 증상 (메인 목적)

<!-- 무엇이 어떻게 잘못되나요? 에러 로그/응답 첨부. 영상·스크린샷에 다른 플레이어 닉네임이 보이면 가려 주세요 -->

## 상세 작업 내용

<!-- 재현 방법, 원인 파악/수정 방향 -->

**재현 방법**
1.
2.

**기대 동작 vs 실제 동작**
-

**감지 오류라면**
- 영상 정보 (기기/화면 비율, 맵, 감시자, 생존자):
- 장면 시각:
- 화면 프로필:

## 테스트 내용

- [ ] backend: `./gradlew build` 통과
- [ ] backend: `ApplicationModules.verify()` 통과 (모듈 경계 검증)
- [ ] worker: 테스트 통과 (워커를 바꾼 경우)
- [ ] 재현 케이스를 검증하는 테스트 추가

## 비고

<!-- 관련 모듈(common/user/match/analysis/judgment/ranker/report/app/worker/knowledge), 브랜치/커밋, 참고 링크 등 -->
