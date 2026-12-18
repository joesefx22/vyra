-- ============================================================================
-- FocusClass: إدارة قائمة الطلبة وكروتهم (NFC / QR) وسجل الحضور والغياب
-- ============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- 1. جدول قائمة الطلبة المسجلين عند كل مدرس
CREATE TABLE IF NOT EXISTS public.roster_students (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    full_name TEXT NOT NULL,
    student_code TEXT,
    card_token TEXT NOT NULL UNIQUE,
    nfc_linked BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_roster_students_teacher
    ON public.roster_students(teacher_id);

-- 2. جدول الحضور والغياب لكل حصة
CREATE TABLE IF NOT EXISTS public.session_attendance (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES public.sessions(id) ON DELETE CASCADE,
    roster_student_id UUID NOT NULL REFERENCES public.roster_students(id) ON DELETE CASCADE,
    status TEXT NOT NULL DEFAULT 'ABSENT' CHECK (status IN ('PRESENT', 'ABSENT')),
    method TEXT NOT NULL DEFAULT 'MANUAL' CHECK (method IN ('NFC', 'QR', 'MANUAL')),
    checked_in_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (session_id, roster_student_id)
);

CREATE INDEX IF NOT EXISTS idx_session_attendance_session
    ON public.session_attendance(session_id);

-- تأكيد وجود دالة التحقق من مدرس الجلسة
CREATE OR REPLACE FUNCTION public.is_session_teacher(p_session_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
SECURITY DEFINER
STABLE
SET search_path = public
AS $$
    SELECT EXISTS (
        SELECT 1 FROM public.sessions
        WHERE id = p_session_id AND teacher_id = auth.uid()
    );
$$;

-- 3. سياسات الحماية (RLS)
ALTER TABLE public.roster_students ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.session_attendance ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "roster_students_teacher_all" ON public.roster_students;
CREATE POLICY "roster_students_teacher_all" ON public.roster_students
    FOR ALL TO authenticated
    USING (auth.uid() = teacher_id)
    WITH CHECK (auth.uid() = teacher_id);

DROP POLICY IF EXISTS "session_attendance_teacher_all" ON public.session_attendance;
CREATE POLICY "session_attendance_teacher_all" ON public.session_attendance
    FOR ALL TO authenticated
    USING (public.is_session_teacher(session_id))
    WITH CHECK (public.is_session_teacher(session_id));

-- 4. دوال RPC لإضافة الطالب وربط الكارت وتسجيل الحضور
CREATE OR REPLACE FUNCTION public.create_roster_student(
    p_full_name TEXT,
    p_student_code TEXT DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_role TEXT;
    v_token TEXT;
    v_row public.roster_students;
BEGIN
    SELECT role INTO v_role FROM public.profiles WHERE id = v_uid;
    IF v_role IS DISTINCT FROM 'TEACHER' THEN
        RAISE EXCEPTION 'هذه العملية متاحة للمدرسين فقط';
    END IF;

    IF trim(COALESCE(p_full_name, '')) = '' THEN
        RAISE EXCEPTION 'يرجى إدخال اسم الطالب';
    END IF;

    v_token := encode(gen_random_bytes(16), 'hex');

    INSERT INTO public.roster_students (teacher_id, full_name, student_code, card_token, nfc_linked)
    VALUES (
        v_uid,
        trim(p_full_name),
        NULLIF(trim(COALESCE(p_student_code, '')), ''),
        v_token,
        false
    )
    RETURNING * INTO v_row;

    RETURN to_jsonb(v_row);
END;
$$;

CREATE OR REPLACE FUNCTION public.mark_student_nfc_linked(
    p_roster_student_id UUID
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_row public.roster_students;
BEGIN
    UPDATE public.roster_students
    SET nfc_linked = true
    WHERE id = p_roster_student_id AND teacher_id = v_uid
    RETURNING * INTO v_row;

    IF v_row.id IS NULL THEN
        RAISE EXCEPTION 'لم يتم العثور على الطالب في قائمتك';
    END IF;

    RETURN to_jsonb(v_row);
END;
$$;

CREATE OR REPLACE FUNCTION public.mark_attendance_by_token(
    p_session_id UUID,
    p_card_token TEXT,
    p_method TEXT
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_clean_method TEXT := upper(trim(COALESCE(p_method, 'NFC')));
    v_student public.roster_students;
    v_existing_status TEXT;
BEGIN
    IF NOT public.is_session_teacher(p_session_id) THEN
        RAISE EXCEPTION 'لا تملك صلاحية تعديل حضور هذه الحصة';
    END IF;

    IF v_clean_method NOT IN ('NFC', 'QR') THEN
        v_clean_method := 'NFC';
    END IF;

    SELECT * INTO v_student
    FROM public.roster_students
    WHERE teacher_id = v_uid
      AND card_token = trim(p_card_token)
    LIMIT 1;

    IF v_student.id IS NULL THEN
        RAISE EXCEPTION 'هذا الكارت غير مسجل لأي طالب في قائمتك';
    END IF;

    SELECT status INTO v_existing_status
    FROM public.session_attendance
    WHERE session_id = p_session_id
      AND roster_student_id = v_student.id;

    INSERT INTO public.session_attendance (
        session_id, roster_student_id, status, method, checked_in_at, updated_at
    )
    VALUES (
        p_session_id, v_student.id, 'PRESENT', v_clean_method, now(), now()
    )
    ON CONFLICT (session_id, roster_student_id)
    DO UPDATE SET
        status = 'PRESENT',
        method = CASE
            WHEN public.session_attendance.status = 'PRESENT'
                 AND public.session_attendance.method IN ('NFC', 'QR')
            THEN public.session_attendance.method
            ELSE EXCLUDED.method
        END,
        checked_in_at = COALESCE(public.session_attendance.checked_in_at, now()),
        updated_at = now();

    RETURN jsonb_build_object(
        'roster_student_id', v_student.id,
        'student_name', v_student.full_name,
        'method', v_clean_method,
        'already_present', (v_existing_status = 'PRESENT')
    );
END;
$$;

CREATE OR REPLACE FUNCTION public.toggle_manual_attendance(
    p_session_id UUID,
    p_roster_student_id UUID,
    p_present BOOLEAN
)
RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
    v_uid UUID := auth.uid();
BEGIN
    IF NOT public.is_session_teacher(p_session_id) THEN
        RAISE EXCEPTION 'لا تملك صلاحية تعديل حضور هذه الحصة';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM public.roster_students
        WHERE id = p_roster_student_id AND teacher_id = v_uid
    ) THEN
        RAISE EXCEPTION 'هذا الطالب غير موجود في قائمتك';
    END IF;

    INSERT INTO public.session_attendance (
        session_id, roster_student_id, status, method, checked_in_at, updated_at
    )
    VALUES (
        p_session_id,
        p_roster_student_id,
        CASE WHEN p_present THEN 'PRESENT' ELSE 'ABSENT' END,
        'MANUAL',
        CASE WHEN p_present THEN now() ELSE NULL END,
        now()
    )
    ON CONFLICT (session_id, roster_student_id)
    DO UPDATE SET
        status = EXCLUDED.status,
        method = 'MANUAL',
        checked_in_at = EXCLUDED.checked_in_at,
        updated_at = now();
END;
$$;

-- 5. الصلاحيات (GRANT) وتفعيل البث اللحظي (Realtime)
GRANT SELECT, INSERT, UPDATE, DELETE ON public.roster_students TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.session_attendance TO authenticated;

GRANT EXECUTE ON FUNCTION public.is_session_teacher(UUID) TO authenticated;
GRANT EXECUTE ON FUNCTION public.create_roster_student(TEXT, TEXT) TO authenticated;
GRANT EXECUTE ON FUNCTION public.mark_student_nfc_linked(UUID) TO authenticated;
GRANT EXECUTE ON FUNCTION public.mark_attendance_by_token(UUID, TEXT, TEXT) TO authenticated;
GRANT EXECUTE ON FUNCTION public.toggle_manual_attendance(UUID, UUID, BOOLEAN) TO authenticated;

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['roster_students', 'session_attendance']
    LOOP
        IF NOT EXISTS (
            SELECT 1
            FROM pg_publication_tables
            WHERE pubname = 'supabase_realtime'
              AND schemaname = 'public'
              AND tablename = tbl
        ) THEN
            EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', tbl);
        END IF;
    END LOOP;
END;
$$;