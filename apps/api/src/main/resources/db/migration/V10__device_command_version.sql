-- 기기 응답과 시간 초과 배치가 같은 명령을 동시에 처리하면 나중 커밋이 실패하게 한다 (낙관적 락)
alter table device_commands add column version bigint not null default 0;
