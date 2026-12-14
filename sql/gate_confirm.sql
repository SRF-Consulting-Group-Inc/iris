-- Add the gate arm confirmation system attributes.
--
-- gate_confirm_open, gate_confirm_change and gate_confirm_close turn on a
-- confirmation dialog for the Open, Change and Close buttons on the Gates
-- tab.  They default to false (no dialog).  Rows that already exist are
-- left alone, so running this again does not change a site's settings.
--
-- The IRIS server may stay running; clients read the new values when the
-- next button is pressed.
--
--   psql -v ON_ERROR_STOP=1 -f gate_confirm.sql tms
--
-- To turn a dialog on afterwards:
--
--   UPDATE iris.system_attribute SET value = 'true'
--       WHERE name = 'gate_confirm_close';

BEGIN;

INSERT INTO iris.system_attribute (name, value)
    VALUES ('gate_confirm_change', 'false'),
           ('gate_confirm_close', 'false'),
           ('gate_confirm_open', 'false')
    ON CONFLICT (name) DO NOTHING;

COMMIT;
