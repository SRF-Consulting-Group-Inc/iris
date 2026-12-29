-- Add the gate arm confirmation system attribute.
--
-- gate_confirm turns on a confirmation dialog for the Open, Change and
-- Close buttons on the Gates tab, and for phase changes of gate arm plans
-- on the Plan tab.  It defaults to false (no dialog).  If the row already
-- exists it is left alone, so running this again does not change a site's
-- setting.
--
-- An earlier version used one attribute per button: gate_confirm_open,
-- gate_confirm_change and gate_confirm_close.  If any of those is true,
-- gate_confirm starts out true.  The three old rows are then removed.

BEGIN;

INSERT INTO iris.system_attribute (name, value)
    SELECT 'gate_confirm',
           CASE WHEN EXISTS (
               SELECT 1 FROM iris.system_attribute
               WHERE name IN ('gate_confirm_change', 'gate_confirm_close',
                              'gate_confirm_open')
                 AND lower(value) = 'true'
           ) THEN 'true' ELSE 'false' END
    ON CONFLICT (name) DO NOTHING;

DELETE FROM iris.system_attribute
    WHERE name IN ('gate_confirm_change', 'gate_confirm_close',
                   'gate_confirm_open');

COMMIT;
