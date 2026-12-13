-- Expand supported book formats, add library transfer history, add FK/reverse-lookup indexes, and persist advanced settings.

ALTER TABLE book_files
    DROP CONSTRAINT IF EXISTS book_files_format_check,
    ADD CONSTRAINT book_files_format_check CHECK (
        (format)::text = ANY (
            (ARRAY['EPUB', 'PDF', 'MOBI', 'AZW', 'AZW3', 'KFX', 'FB2', 'TXT', 'CBZ', 'DJVU'])::text[]
        )
    );

ALTER TABLE book_uploads
    DROP CONSTRAINT IF EXISTS book_uploads_format_check,
    ADD CONSTRAINT book_uploads_format_check CHECK (
        (format)::text = ANY (
            (ARRAY['EPUB', 'PDF', 'MOBI', 'AZW', 'AZW3', 'KFX', 'FB2', 'TXT', 'CBZ', 'DJVU'])::text[]
        )
    );

CREATE TABLE IF NOT EXISTS library_transfer_jobs (
    id uuid PRIMARY KEY,
    kind character varying(16) NOT NULL CHECK (kind IN ('EXPORT', 'IMPORT')),
    status character varying(16) NOT NULL CHECK (status IN ('RUNNING', 'SUCCEEDED', 'PARTIAL', 'FAILED')),
    requested_by uuid REFERENCES app_users(id) ON DELETE SET NULL,
    library_root_id uuid REFERENCES library_roots(id) ON DELETE SET NULL,
    source_name character varying(512) NOT NULL,
    layout character varying(32),
    total_items integer NOT NULL DEFAULT 0,
    imported_count integer NOT NULL DEFAULT 0,
    duplicate_count integer NOT NULL DEFAULT 0,
    failed_count integer NOT NULL DEFAULT 0,
    error_message character varying(1024),
    items_json jsonb NOT NULL DEFAULT '[]'::jsonb,
    created_at timestamp with time zone NOT NULL DEFAULT now(),
    completed_at timestamp with time zone
);

CREATE INDEX IF NOT EXISTS library_transfer_jobs_created_idx ON library_transfer_jobs (created_at DESC);
CREATE INDEX IF NOT EXISTS ix_library_transfer_jobs_requested_by ON library_transfer_jobs (requested_by) WHERE (requested_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_library_transfer_jobs_root ON library_transfer_jobs (library_root_id) WHERE (library_root_id IS NOT NULL);

CREATE INDEX IF NOT EXISTS ix_annotations_book ON annotations USING btree (book_id);
CREATE INDEX IF NOT EXISTS ix_article_asset_links_asset ON article_asset_links USING btree (asset_id);
CREATE INDEX IF NOT EXISTS ix_article_assets_owner ON article_assets USING btree (owner_id);
CREATE INDEX IF NOT EXISTS ix_article_collection_articles_article ON article_collection_articles USING btree (article_id);
CREATE INDEX IF NOT EXISTS ix_article_posts_article_created ON article_posts USING btree (article_id, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS ix_articles_owner_created ON articles USING btree (owner_id, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_articles_cover_asset ON articles USING btree (cover_asset_id) WHERE (cover_asset_id IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_batch_job_execution_instance ON batch_job_execution USING btree (job_instance_id);
CREATE INDEX IF NOT EXISTS ix_batch_job_execution_params_exec ON batch_job_execution_params USING btree (job_execution_id);
CREATE INDEX IF NOT EXISTS ix_batch_step_execution_job_exec ON batch_step_execution USING btree (job_execution_id);
CREATE INDEX IF NOT EXISTS ix_book_authors_author ON book_authors USING btree (author_id, book_id);
CREATE INDEX IF NOT EXISTS ix_book_categories_created_by ON book_categories USING btree (created_by) WHERE (created_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_book_content_claims_book ON book_content_claims USING btree (book_id);
CREATE INDEX IF NOT EXISTS ix_book_cover_assets_created_by ON book_cover_assets USING btree (created_by) WHERE (created_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_book_knowledge_file ON book_knowledge USING btree (file_id);
CREATE INDEX IF NOT EXISTS ix_book_tags_tag ON book_tags USING btree (tag_id, book_id);
CREATE INDEX IF NOT EXISTS ix_book_uploads_root ON book_uploads USING btree (library_root_id);
CREATE INDEX IF NOT EXISTS ix_book_uploads_committed_book ON book_uploads USING btree (committed_book_id) WHERE (committed_book_id IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_book_uploads_duplicate_book ON book_uploads USING btree (duplicate_book_id) WHERE (duplicate_book_id IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_booklist_entries_book ON booklist_entries USING btree (book_id);
CREATE INDEX IF NOT EXISTS ix_books_cover_asset ON books USING btree (cover_asset_id) WHERE (cover_asset_id IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_catalog_duplicate_candidates_book ON catalog_duplicate_candidates USING btree (existing_book_id) WHERE (existing_book_id IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_categories_created_by ON categories USING btree (created_by) WHERE (created_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_display_catalog_entries_book ON display_catalog_entries USING btree (book_id);
CREATE INDEX IF NOT EXISTS ix_display_catalog_entries_created_by ON display_catalog_entries USING btree (created_by) WHERE (created_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_file_operation_previews_actor ON file_operation_previews USING btree (requested_by);
CREATE INDEX IF NOT EXISTS ix_file_operation_previews_source_root ON file_operation_previews USING btree (source_root_id) WHERE (source_root_id IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_file_operation_previews_target_root ON file_operation_previews USING btree (target_root_id) WHERE (target_root_id IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_file_operations_source_root ON file_operations USING btree (source_root_id) WHERE (source_root_id IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_file_operations_target_root ON file_operations USING btree (target_root_id) WHERE (target_root_id IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_file_versions_root ON file_versions USING btree (library_root_id);
CREATE INDEX IF NOT EXISTS ix_file_versions_created_by ON file_versions USING btree (created_by) WHERE (created_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_reader_fonts_uploaded_by ON reader_fonts USING btree (uploaded_by) WHERE (uploaded_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_reading_positions_book ON reading_positions USING btree (book_id);
CREATE INDEX IF NOT EXISTS ix_reading_time_daily_book ON reading_time_daily USING btree (book_id);
CREATE INDEX IF NOT EXISTS ix_recycle_bin_entries_book_file ON recycle_bin_entries USING btree (book_file_id);
CREATE INDEX IF NOT EXISTS ix_recycle_bin_entries_root ON recycle_bin_entries USING btree (library_root_id);
CREATE INDEX IF NOT EXISTS ix_recycle_bin_entries_deleted_by ON recycle_bin_entries USING btree (deleted_by) WHERE (deleted_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_ai_provider_settings_updated_by ON ai_provider_settings (updated_by) WHERE (updated_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_ai_settings_updated_by ON ai_settings (updated_by) WHERE (updated_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_role_permission_policy_updated_by ON role_permission_policy (updated_by) WHERE (updated_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_metadata_provider_settings_updated_by ON metadata_provider_settings (updated_by) WHERE (updated_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_system_update_state_updated_by ON system_update_state (updated_by) WHERE (updated_by IS NOT NULL);
CREATE INDEX IF NOT EXISTS ix_system_upgrade_jobs_requested_by ON system_upgrade_jobs (requested_by) WHERE (requested_by IS NOT NULL);

CREATE TABLE IF NOT EXISTS advanced_settings (
    id integer NOT NULL,
    settings jsonb NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT advanced_settings_id_check CHECK ((id = 1)),
    CONSTRAINT advanced_settings_pkey PRIMARY KEY (id)
);

INSERT INTO advanced_settings(id, settings) VALUES (1, '{}'::jsonb) ON CONFLICT (id) DO NOTHING;
