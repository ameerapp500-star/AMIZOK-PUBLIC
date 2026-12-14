-- Prevent duplicate abuse reports caused by repeated taps or network retries.
-- Keep the earliest report if legacy data already contains duplicates.
DELETE FROM reports
WHERE id IN (
  SELECT id FROM (
    SELECT id,ROW_NUMBER() OVER (
      PARTITION BY reporter_id,target_type,target_id,reason
      ORDER BY created_at ASC,id ASC
    ) AS duplicate_rank
    FROM reports
  )
  WHERE duplicate_rank > 1
);
CREATE UNIQUE INDEX IF NOT EXISTS reports_reporter_target_reason_unique
  ON reports(reporter_id,target_type,target_id,reason);
