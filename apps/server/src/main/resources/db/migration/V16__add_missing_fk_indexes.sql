-- Add missing B-Tree indexes on foreign key leading columns (PostgreSQL does not auto-index FKs).
CREATE INDEX IF NOT EXISTS idx_book_knowledge_terms_book_id
    ON book_knowledge_terms (book_id);

CREATE INDEX IF NOT EXISTS idx_user_book_states_user_id
    ON user_book_states (user_id);
