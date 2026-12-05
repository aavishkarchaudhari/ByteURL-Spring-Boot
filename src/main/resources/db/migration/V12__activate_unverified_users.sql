update users
set status = 'ACTIVE',
    email_verified_at = coalesce(email_verified_at, now())
where status = 'PENDING_VERIFICATION';
