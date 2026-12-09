-- refresh token 저장소를 Redis로 옮겼다 (ADR 0014). 남아 있던 토큰은 무효가 되고 사용자는 다시 로그인한다.
DROP TABLE refresh_token;
