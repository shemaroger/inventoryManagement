-- A reversal is an ordinary journal entry (source_type REVERSAL) with every line's debit and
-- credit swapped, pointing back at the entry it cancels. UNIQUE: an entry can be reversed once.
ALTER TABLE journal_entries ADD COLUMN reverses_entry_id BIGINT UNIQUE REFERENCES journal_entries(id);
