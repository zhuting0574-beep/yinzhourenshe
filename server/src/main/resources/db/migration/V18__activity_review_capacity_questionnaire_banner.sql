ALTER TABLE activities
  ADD COLUMN participant_limit INT NOT NULL DEFAULT 0 AFTER review_required;

ALTER TABLE activity_participations
  ADD COLUMN review_note VARCHAR(1000) NULL,
  ADD COLUMN review_note_admin_id BIGINT NULL,
  ADD COLUMN review_note_updated_at DATETIME NULL,
  ADD COLUMN reject_reason VARCHAR(1000) NULL;

ALTER TABLE questionnaire_questions
  ADD COLUMN allow_other BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN deleted_at DATETIME NULL;

ALTER TABLE content_items
  ADD COLUMN link_type VARCHAR(20) NOT NULL DEFAULT 'NONE',
  ADD COLUMN questionnaire_id BIGINT NULL;

UPDATE content_items
SET link_type = CASE WHEN activity_id IS NULL THEN 'NONE' ELSE 'ACTIVITY' END
WHERE content_type = 'BANNER';

CREATE TABLE questionnaire_popup_dismissals (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  questionnaire_id BIGINT NOT NULL,
  dismissed_at DATETIME NOT NULL,
  UNIQUE KEY uk_questionnaire_popup_dismissal(user_id, questionnaire_id),
  INDEX idx_questionnaire_popup_user(user_id)
);

CREATE INDEX idx_activity_participation_review ON activity_participations(activity_id,status,registered_at);
CREATE INDEX idx_content_questionnaire_link ON content_items(content_type,questionnaire_id,enabled);
