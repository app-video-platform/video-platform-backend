--liquibase formatted sql
--changeset video-platform:42-align-profile-text-limits
-- Match the supported UpdateUserRequest limits without truncating existing data.
ALTER TABLE users ALTER COLUMN bio TYPE VARCHAR(1000);
ALTER TABLE users ALTER COLUMN tagline_mission TYPE VARCHAR(500);
ALTER TABLE users ALTER COLUMN website TYPE VARCHAR(255);
