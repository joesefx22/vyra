-- تفعيل الإضافات الأساسية للتشفير وتوليد المعرفات
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- 1. جدول المستخدمين والأدوار
CREATE TABLE IF NOT EXISTS public.profiles (
    id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    full_name TEXT NOT NULL,
    role TEXT NOT NULL CHECK (role IN ('TEACHER', 'STUDENT')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- إنشاء بروفايل تلقائياً عند تسجيل مستخدم جديد
CREATE OR REPLACE FUNCTION public.handle_new_user()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
BEGIN
    INSERT INTO public.profiles (id, full_name, role)
    VALUES (
        NEW.id,
        COALESCE(NEW.raw_user_meta_data->>'full_name', 'مستخدم'),
        COALESCE(NEW.raw_user_meta_data->>'role', 'STUDENT')
    );
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
CREATE TRIGGER on_auth_user_created
    AFTER INSERT ON auth.users
    FOR EACH ROW EXECUTE FUNCTION public.handle_new_user();

-- 2. جدول كروت الـ NFC الخاصة بالمدرسين (يُخزّن SHA-256 Hash فقط للأمان)
CREATE TABLE IF NOT EXISTS public.teacher_cards (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    card_token_hash TEXT NOT NULL UNIQUE,
    label TEXT DEFAULT 'الكارت الأساسي',
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 3. جدول الجلسات (خالٍ من unlock_token لحماية رمز الخروج من الطلبة)
CREATE TABLE IF NOT EXISTS public.sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    teacher_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    title TEXT NOT NULL DEFAULT 'حصة دراسية',
    join_code TEXT NOT NULL,
    duration_minutes INT NOT NULL CHECK (duration_minutes BETWEEN 1 AND 360),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ends_at TIMESTAMPTZ NOT NULL,
    status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ENDED')),
    pdf_url TEXT
);

ALTER TABLE public.sessions DROP COLUMN IF EXISTS unlock_token;

CREATE INDEX IF NOT EXISTS idx_sessions_teacher_status ON public.sessions(teacher_id, status);

-- 4. جدول أسرار الجلسة (متاح للمدرس فقط — يحتوي على رمز الخروج الفردي وبصمته)
CREATE TABLE IF NOT EXISTS public.session_secrets (
    session_id UUID PRIMARY KEY REFERENCES public.sessions(id) ON DELETE CASCADE,
    teacher_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    unlock_token TEXT NOT NULL,
    unlock_token_hash TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 5. جدول الطلبة الحاضرين في الجلسة
CREATE TABLE IF NOT EXISTS public.session_participants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES public.sessions(id) ON DELETE CASCADE,
    student_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    student_name TEXT NOT NULL,
    entry_method TEXT NOT NULL CHECK (entry_method IN ('NFC', 'QR')),
    focus_status TEXT NOT NULL DEFAULT 'FOCUSED' CHECK (focus_status IN ('FOCUSED', 'VIOLATION', 'EXITED')),
    total_away_seconds INT NOT NULL DEFAULT 0,
    hand_raised_at TIMESTAMPTZ,
    joined_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (session_id, student_id)
);

CREATE INDEX IF NOT EXISTS idx_participants_session ON public.session_participants(session_id);

-- 6. جدول الأسئلة المباشرة
CREATE TABLE IF NOT EXISTS public.questions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES public.sessions(id) ON DELETE CASCADE,
    prompt TEXT NOT NULL,
    options JSONB NOT NULL,
    correct_index INT NOT NULL CHECK (correct_index >= 0),
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_questions_session ON public.questions(session_id);

-- 7. جدول إجابات الطلبة
CREATE TABLE IF NOT EXISTS public.answers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    question_id UUID NOT NULL REFERENCES public.questions(id) ON DELETE CASCADE,
    session_id UUID NOT NULL REFERENCES public.sessions(id) ON DELETE CASCADE,
    student_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    selected_index INT NOT NULL CHECK (selected_index >= 0),
    is_correct BOOLEAN NOT NULL,
    answered_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (question_id, student_id)
);

-- 8. جدول سجل أحداث التركيز والخروج
CREATE TABLE IF NOT EXISTS public.focus_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES public.sessions(id) ON DELETE CASCADE,
    student_id UUID NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    event_type TEXT NOT NULL CHECK (event_type IN ('LEFT_APP', 'RETURNED', 'UNLOCKED_BY_NFC', 'UNLOCKED_BY_QR', 'TIME_ENDED')),
    duration_seconds INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- تفعيل البث اللحظي (Realtime) بشكل آمن وقابل لإعادة التشغيل دون أخطاء
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'sessions',
        'session_participants',
        'questions',
        'answers',
        'focus_events'
    ]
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
