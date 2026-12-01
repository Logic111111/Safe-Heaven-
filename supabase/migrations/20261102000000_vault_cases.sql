-- Standalone evidence-vault cases (Black Box recordings, Taxi Photos, files added from the phone)
-- live in `alerts` with status 'vault' and no location, so the haven trigger never pages anyone.
alter table public.alerts drop constraint alerts_status_check;
alter table public.alerts add constraint alerts_status_check
  check (status in ('silent', 'active', 'resolved', 'vault'));

-- 'file' = evidence picked from the phone (screenshot, video, PDF...), stored with its own type.
alter table public.evidence_chunks drop constraint evidence_chunks_kind_check;
alter table public.evidence_chunks add constraint evidence_chunks_kind_check
  check (kind in ('photo', 'audio', 'file'));
