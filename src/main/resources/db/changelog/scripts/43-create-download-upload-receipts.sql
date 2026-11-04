--liquibase formatted sql
--changeset video-platform:43-create-download-upload-receipts
CREATE TABLE download_upload_receipts (
    id UUID PRIMARY KEY,
    object_key VARCHAR(1024) NOT NULL UNIQUE,
    owner_id UUID NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    product_id UUID NOT NULL,
    section_id UUID NOT NULL REFERENCES sections_download_products(id) ON DELETE CASCADE,
    file_name VARCHAR(255) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    confirmed_file_id UUID
);
CREATE INDEX idx_download_upload_receipt_expiry ON download_upload_receipts(expires_at);
