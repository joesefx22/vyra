-- 1. جلب توقيت السيرفر الموثوق بالميلي ثانية
CREATE OR REPLACE FUNCTION public.get_server_time_ms()
RETURNS BIGINT
LANGUAGE sql
STABLE
SET search_path = public, extensions
AS $$
    SELECT (EXTRACT(EPOCH FROM now()) * 1000)::BIGINT;
$$;

-- 2. تسجيل كارت NFC جديد للمدرس (يلغي الكروت القديمة تلقائياً ويخزن الـ Hash)
CREATE OR REPLACE FUNCTION public.register_teacher_card(p_raw_token TEXT, p_label TEXT DEFAULT 'كارت المدرس')
RETURNS UUID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_role TEXT;
    v_hash TEXT;
    v_card_id UUID;
BEGIN
    SELECT role INTO v_role FROM public.profiles WHERE id = v_uid;
    IF v_role IS DISTINCT FROM 'TEACHER' THEN
        RAISE EXCEPTION 'هذه العملية متاحة للمدرسين فقط';
    END IF;

    v_hash := encode(digest(p_raw_token, 'sha256'), 'hex');

    UPDATE public.teacher_cards
    SET is_active = false
    WHERE teacher_id = v_uid AND is_active = true;

    INSERT INTO public.teacher_cards (teacher_id, card_token_hash, label, is_active)
    VALUES (v_uid, v_hash, p_label, true)
    RETURNING id INTO v_card_id;

    RETURN v_card_id;
END;
$$;

-- 3. إنشاء جلسة جديدة للمدرس وحفظ رمز الخروج في جدول session_secrets المعزول
CREATE OR REPLACE FUNCTION public.create_study_session(
    p_title TEXT,
    p_duration_minutes INT,
    p_pdf_url TEXT DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_role TEXT;
    v_join_code TEXT;
    v_unlock_token TEXT;
    v_unlock_hash TEXT;
    v_session public.sessions;
BEGIN
    SELECT role INTO v_role FROM public.profiles WHERE id = v_uid;
    IF v_role IS DISTINCT FROM 'TEACHER' THEN
        RAISE EXCEPTION 'فقط المدرس يمكنه بدء جلسة';
    END IF;

    UPDATE public.sessions
    SET status = 'ENDED'
    WHERE teacher_id = v_uid AND status = 'ACTIVE';

    v_join_code := upper(substr(encode(gen_random_bytes(4), 'hex'), 1, 6));
    v_unlock_token := encode(gen_random_bytes(12), 'hex');
    v_unlock_hash := encode(digest(v_unlock_token, 'sha256'), 'hex');

    INSERT INTO public.sessions (
        teacher_id, title, join_code, duration_minutes, started_at, ends_at, status, pdf_url
    )
    VALUES (
        v_uid,
        COALESCE(NULLIF(trim(p_title), ''), 'حصة دراسية'),
        v_join_code,
        p_duration_minutes,
        now(),
        now() + make_interval(mins => p_duration_minutes),
        'ACTIVE',
        p_pdf_url
    )
    RETURNING * INTO v_session;

    INSERT INTO public.session_secrets (session_id, teacher_id, unlock_token, unlock_token_hash)
    VALUES (v_session.id, v_uid, v_unlock_token, v_unlock_hash);

    RETURN jsonb_build_object(
        'session_id', v_session.id,
        'title', v_session.title,
        'join_code', v_session.join_code,
        'unlock_token', v_unlock_token,
        'ends_at_epoch_ms', (EXTRACT(EPOCH FROM v_session.ends_at) * 1000)::BIGINT,
        'server_now_epoch_ms', (EXTRACT(EPOCH FROM now()) * 1000)::BIGINT
    );
END;
$$;

-- 4. دالة داخلية موحدة لإرجاع حزمة دخول الطالب (تُرسل بصمة SHA-256 فقط وليس الرمز النصي)
CREATE OR REPLACE FUNCTION public._build_join_payload(
    p_session public.sessions,
    p_student_id UUID,
    p_entry_method TEXT
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_student_name TEXT;
    v_teacher_name TEXT;
    v_card_hash TEXT;
    v_unlock_hash TEXT;
BEGIN
    SELECT full_name INTO v_student_name FROM public.profiles WHERE id = p_student_id;
    SELECT full_name INTO v_teacher_name FROM public.profiles WHERE id = p_session.teacher_id;

    SELECT card_token_hash INTO v_card_hash
    FROM public.teacher_cards
    WHERE teacher_id = p_session.teacher_id AND is_active = true
    LIMIT 1;

    SELECT unlock_token_hash INTO v_unlock_hash
    FROM public.session_secrets
    WHERE session_id = p_session.id
    LIMIT 1;

    IF v_unlock_hash IS NULL THEN
        RAISE EXCEPTION 'تعذر العثور على بيانات الأمان لهذه الجلسة';
    END IF;

    INSERT INTO public.session_participants (
        session_id, student_id, student_name, entry_method, focus_status, last_seen_at
    )
    VALUES (
        p_session.id, p_student_id, COALESCE(v_student_name, 'طالب'), p_entry_method, 'FOCUSED', now()
    )
    ON CONFLICT (session_id, student_id)
    DO UPDATE SET
        focus_status = 'FOCUSED',
        entry_method = EXCLUDED.entry_method,
        last_seen_at = now();

    RETURN jsonb_build_object(
        'session_id', p_session.id,
        'title', p_session.title,
        'teacher_name', COALESCE(v_teacher_name, 'المدرس'),
        'pdf_url', p_session.pdf_url,
        'ends_at_epoch_ms', (EXTRACT(EPOCH FROM p_session.ends_at) * 1000)::BIGINT,
        'server_now_epoch_ms', (EXTRACT(EPOCH FROM now()) * 1000)::BIGINT,
        'teacher_card_hash', v_card_hash,
        'unlock_token_hash', v_unlock_hash
    );
END;
$$;

-- 5. انضمام الطالب عبر تمرير كارت NFC المدرس
CREATE OR REPLACE FUNCTION public.join_by_nfc_card(p_raw_card_token TEXT)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_hash TEXT;
    v_teacher_id UUID;
    v_session public.sessions;
BEGIN
    IF v_uid IS NULL THEN RAISE EXCEPTION 'يجب تسجيل الدخول أولاً'; END IF;

    v_hash := encode(digest(p_raw_card_token, 'sha256'), 'hex');

    SELECT teacher_id INTO v_teacher_id
    FROM public.teacher_cards
    WHERE card_token_hash = v_hash AND is_active = true
    LIMIT 1;

    IF v_teacher_id IS NULL THEN
        RAISE EXCEPTION 'كارت NFC غير مسجل أو تم إلغاؤه';
    END IF;

    SELECT * INTO v_session
    FROM public.sessions
    WHERE teacher_id = v_teacher_id
      AND status = 'ACTIVE'
      AND ends_at > now()
    ORDER BY started_at DESC
    LIMIT 1;

    IF v_session.id IS NULL THEN
        RAISE EXCEPTION 'لا توجد حصة نشطة حالياً لهذا المدرس';
    END IF;

    RETURN public._build_join_payload(v_session, v_uid, 'NFC');
END;
$$;

-- 6. انضمام الطالب عبر مسح QR Code
CREATE OR REPLACE FUNCTION public.join_by_qr(p_session_id UUID, p_join_code TEXT)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_session public.sessions;
BEGIN
    IF v_uid IS NULL THEN RAISE EXCEPTION 'يجب تسجيل الدخول أولاً'; END IF;

    SELECT * INTO v_session
    FROM public.sessions
    WHERE id = p_session_id
      AND join_code = upper(trim(p_join_code))
      AND status = 'ACTIVE'
      AND ends_at > now()
    LIMIT 1;

    IF v_session.id IS NULL THEN
        RAISE EXCEPTION 'كود الحصة غير صحيح أو انتهت الجلسة';
    END IF;

    RETURN public._build_join_payload(v_session, v_uid, 'QR');
END;
$$;

-- 7. تسجيل إجابة الطالب مع التصحيح الآمن على السيرفر
CREATE OR REPLACE FUNCTION public.submit_student_answer(p_question_id UUID, p_selected_index INT)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_question public.questions;
    v_is_correct BOOLEAN;
BEGIN
    SELECT * INTO v_question FROM public.questions WHERE id = p_question_id AND is_active = true;
    IF v_question.id IS NULL THEN
        RAISE EXCEPTION 'السؤال غير متاح أو تم إغلاقه';
    END IF;

    v_is_correct := (p_selected_index = v_question.correct_index);

    INSERT INTO public.answers (question_id, session_id, student_id, selected_index, is_correct)
    VALUES (p_question_id, v_question.session_id, v_uid, p_selected_index, v_is_correct)
    ON CONFLICT (question_id, student_id)
    DO NOTHING;

    RETURN v_is_correct;
END;
$$;
