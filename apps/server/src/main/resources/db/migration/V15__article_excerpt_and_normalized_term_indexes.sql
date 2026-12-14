-- V15: Persist precomputed article excerpts to eliminate 30MB HTML fetches on list views,
-- backfill article duplicate keys, and add functional NFKC term normalization indexes for series and tags.

ALTER TABLE articles
    ADD COLUMN IF NOT EXISTS excerpt character varying(600) NOT NULL DEFAULT '';

UPDATE articles
SET excerpt = left(
    btrim(
        regexp_replace(
            regexp_replace(
                regexp_replace(
                    coalesce(html, ''),
                    '<(script|style|iframe|form|object|embed|svg|video|audio|template|noscript)\b[^>]*>.*?</\1>',
                    ' ',
                    'gis'
                ),
                '<[^>]+>',
                ' ',
                'g'
            ),
            '[[:space:]]+',
            ' ',
            'g'
        )
    ),
    200
)
WHERE excerpt = '' AND html IS NOT NULL AND html <> '';

CREATE INDEX IF NOT EXISTS ix_articles_visibility_created
    ON articles USING btree (visibility, created_at DESC);

CREATE OR REPLACE FUNCTION humite_normalized_term_name(raw_value text)
RETURNS text
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT lower(btrim(regexp_replace(normalize(coalesce(raw_value, ''), NFKC), '[[:space:]]+', ' ', 'g')));
$$;

CREATE INDEX IF NOT EXISTS ix_series_normalized_term_name
    ON series USING btree (humite_normalized_term_name(name));

CREATE INDEX IF NOT EXISTS ix_tags_normalized_term_name
    ON tags USING btree (humite_normalized_term_name(name));
