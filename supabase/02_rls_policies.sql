ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.teacher_cards ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.sessions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.session_secrets ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.session_participants ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.questions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.answers ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.focus_events ENABLE ROW LEVEL SECURITY;

-- Profiles
DROP POLICY IF EXISTS "profiles_select_authenticated" ON public.profiles;
CREATE POLICY "profiles_select_authenticated" ON public.profiles
    FOR SELECT TO authenticated USING (true);

DROP POLICY IF EXISTS "profiles_update_own" ON public.profiles;
CREATE POLICY "profiles_update_own" ON public.profiles
    FOR UPDATE TO authenticated USING (auth.uid() = id);

-- Teacher Cards (المدرس فقط)
DROP POLICY IF EXISTS "cards_teacher_all" ON public.teacher_cards;
CREATE POLICY "cards_teacher_all" ON public.teacher_cards
    FOR ALL TO authenticated
    USING (auth.uid() = teacher_id)
    WITH CHECK (auth.uid() = teacher_id);

-- Sessions (خالٍ من unlock_token)
DROP POLICY IF EXISTS "sessions_teacher_all" ON public.sessions;
CREATE POLICY "sessions_teacher_all" ON public.sessions
    FOR ALL TO authenticated
    USING (auth.uid() = teacher_id)
    WITH CHECK (auth.uid() = teacher_id);

DROP POLICY IF EXISTS "sessions_student_select" ON public.sessions;
CREATE POLICY "sessions_student_select" ON public.sessions
    FOR SELECT TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.session_participants sp
            WHERE sp.session_id = sessions.id AND sp.student_id = auth.uid()
        )
    );

-- Session Secrets (صلاحية حصرية للمدرس فقط — ممنوع نهائياً على الطلبة)
DROP POLICY IF EXISTS "session_secrets_teacher_all" ON public.session_secrets;
CREATE POLICY "session_secrets_teacher_all" ON public.session_secrets
    FOR ALL TO authenticated
    USING (auth.uid() = teacher_id)
    WITH CHECK (auth.uid() = teacher_id);

-- Session Participants
DROP POLICY IF EXISTS "participants_teacher_all" ON public.session_participants;
CREATE POLICY "participants_teacher_all" ON public.session_participants
    FOR ALL TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.sessions s
            WHERE s.id = session_participants.session_id AND s.teacher_id = auth.uid()
        )
    );

DROP POLICY IF EXISTS "participants_student_select_own" ON public.session_participants;
CREATE POLICY "participants_student_select_own" ON public.session_participants
    FOR SELECT TO authenticated
    USING (student_id = auth.uid());

DROP POLICY IF EXISTS "participants_student_update_own" ON public.session_participants;
CREATE POLICY "participants_student_update_own" ON public.session_participants
    FOR UPDATE TO authenticated
    USING (student_id = auth.uid())
    WITH CHECK (student_id = auth.uid());

-- Questions
DROP POLICY IF EXISTS "questions_teacher_all" ON public.questions;
CREATE POLICY "questions_teacher_all" ON public.questions
    FOR ALL TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.sessions s
            WHERE s.id = questions.session_id AND s.teacher_id = auth.uid()
        )
    );

DROP POLICY IF EXISTS "questions_student_select" ON public.questions;
CREATE POLICY "questions_student_select" ON public.questions
    FOR SELECT TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.session_participants sp
            WHERE sp.session_id = questions.session_id AND sp.student_id = auth.uid()
        )
    );

-- Answers
DROP POLICY IF EXISTS "answers_teacher_select" ON public.answers;
CREATE POLICY "answers_teacher_select" ON public.answers
    FOR SELECT TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.sessions s
            WHERE s.id = answers.session_id AND s.teacher_id = auth.uid()
        )
    );

DROP POLICY IF EXISTS "answers_student_own" ON public.answers;
CREATE POLICY "answers_student_own" ON public.answers
    FOR ALL TO authenticated
    USING (student_id = auth.uid())
    WITH CHECK (student_id = auth.uid());

-- Focus Events
DROP POLICY IF EXISTS "events_teacher_select" ON public.focus_events;
CREATE POLICY "events_teacher_select" ON public.focus_events
    FOR SELECT TO authenticated
    USING (
        EXISTS (
            SELECT 1 FROM public.sessions s
            WHERE s.id = focus_events.session_id AND s.teacher_id = auth.uid()
        )
    );

DROP POLICY IF EXISTS "events_student_insert_own" ON public.focus_events;
CREATE POLICY "events_student_insert_own" ON public.focus_events
    FOR INSERT TO authenticated
    WITH CHECK (student_id = auth.uid());
