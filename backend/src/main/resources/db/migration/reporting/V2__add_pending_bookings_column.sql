-- Add explicit pending_bookings ('BOOKED') count to class_attendance_summary
-- so total_bookings = attended_count + cancelled_bookings + no_show_count + pending_bookings.
ALTER TABLE class_attendance_summary
    ADD COLUMN pending_bookings INT NOT NULL DEFAULT 0;
