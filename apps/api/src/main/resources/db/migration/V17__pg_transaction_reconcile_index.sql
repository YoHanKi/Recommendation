-- 결과를 모르는 취소 요청(UNKNOWN, 오래 멈춘 REQUESTED)을 대사 배치가 1분마다 찾는다.
-- pg_transactions는 5년 보관이라 계속 커지므로, 종류·상태로 좁히는 인덱스를 둔다.
create index ix_pg_transactions_type_status on pg_transactions (type, status, requested_at);
