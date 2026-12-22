"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
const request_1 = require("../../utils/request");
function normalizeDescription(value) {
    if (value == null)
        return '';
    const description = String(value).trim();
    return description.toLowerCase() === 'null' ? '' : description;
}
function questionnaireIdFromOptions(options) {
    if ((options === null || options === void 0 ? void 0 : options.source) === 'checkin')
        return '';
    const directId = String((options === null || options === void 0 ? void 0 : options.id) || '').trim();
    if (directId)
        return directId;
    const rawScene = String((options === null || options === void 0 ? void 0 : options.scene) || '').trim();
    if (rawScene) {
        try {
            return decodeURIComponent(rawScene).replace(/^(?:id|questionnaire|q)=/i, '').trim();
        }
        catch (_a) {
            return rawScene.replace(/^(?:id|questionnaire|q)=/i, '').trim();
        }
    }
    return String(getApp().globalData.pendingQuestionnaireId || '').trim();
}
function questionSelection(question, answer) {
    const value = answer != null && typeof answer === 'object' && !Array.isArray(answer) ? answer.value : answer;
    const selected = Array.isArray(value) ? value : [value];
    return {
        ...question,
        options: question.options.map((option) => ({ ...option, checked: selected.includes(option.value) })),
        showOther: !!question.allow_other && selected.includes('其他'),
    };
}
Page({
    data: { questionnaire: null, questions: [], answers: {}, submitting: false, otherInputs: {}, loading: true, loadError: false, requestedQuestionnaireId: '' },
    onLoad(options) {
        const questionnaireId = questionnaireIdFromOptions(options);
        getApp().globalData.pendingQuestionnaireId = '';
        this.setData({ requestedQuestionnaireId: questionnaireId });
        this.loadQuestionnaire(questionnaireId);
    },
    loadQuestionnaire(questionnaireId = '') {
        this.setData({ loading: true, loadError: false });
        return (0, request_1.requireLogin)()
            .then(() => (0, request_1.request)(questionnaireId
            ? `/mini/questionnaires/${encodeURIComponent(questionnaireId)}`
            : '/mini/questionnaires/active', { silent: true }))
            .then((q) => {
            if (!q) {
                this.setData({ questionnaire: null, questions: [], answers: {}, otherInputs: {}, loading: false, loadError: false });
                return;
            }
            const answers = q.submittedAnswers != null ? q.submittedAnswers : {};
            this.setData({
                questionnaire: {
                    ...q,
                    description: normalizeDescription(q.description),
                    headerTitle: q.header_title || q.headerTitle || '',
                    effectiveImageUrl: q.effective_image_url || q.popup_image_url || '',
                    rewardPoints: Number(q.reward_points != null ? q.reward_points : (q.rewardPoints != null ? q.rewardPoints : 100)),
                    hasSubmittedAnswers: q.submittedAnswers != null,
                },
                answers,
                otherInputs: {},
                questions: (q.questions || []).map((x) => {
                    const options = JSON.parse(x.options_json || '[]');
                    if (x.allow_other && !options.includes('其他'))
                        options.push('其他');
                    return questionSelection({ ...x, options: options.map((value) => ({ value })) }, answers[x.id]);
                }),
                loading: false,
                loadError: false,
            });
        })
            .catch(() => this.setData({ questionnaire: null, questions: [], answers: {}, otherInputs: {}, loading: false, loadError: true }));
    },
    retryLoad() {
        this.loadQuestionnaire(this.data.requestedQuestionnaireId);
    },
    back() {
        wx.navigateBack({ fail: () => this.home() });
    },
    home() {
        wx.switchTab({ url: '/pages/home/home' });
    },
    change(e) {
        const q = this.data.questionnaire;
        if (q && q.completedThisMonth)
            return;
        const id = String(e.currentTarget.dataset.id);
        const question = this.data.questions.find((item) => String(item.id) === id);
        const value = e.detail.value;
        const answer = (question === null || question === void 0 ? void 0 : question.allow_other) ? { value, otherText: this.data.otherInputs[id] || '' } : value;
        if (question && question.question_type === 'TEXT') {
            this.setData({ [`answers.${id}`]: answer });
            return;
        }
        const questions = this.data.questions.map((item) => String(item.id) === id
            ? questionSelection(item, answer)
            : item);
        this.setData({ [`answers.${id}`]: answer, questions });
    },
    inputOther(e) {
        const q = this.data.questionnaire;
        if (q && q.completedThisMonth)
            return;
        const id = String(e.currentTarget.dataset.id);
        const value = e.detail.value;
        const current = this.data.answers[id];
        this.setData({ [`otherInputs.${id}`]: value, [`answers.${id}`]: { value: (current === null || current === void 0 ? void 0 : current.value) || '', otherText: value } });
    },
    submit() {
        const q = this.data.questionnaire;
        if (!q || q.completedThisMonth || this.data.submitting)
            return;
        this.setData({ submitting: true });
        (0, request_1.request)(`/mini/questionnaires/${q.id}/submit`, {
            method: 'POST',
            data: { answers: this.data.answers },
        })
            .then(() => wx.showModal({
            title: '提交成功',
            content: `已获得${Number(q.rewardPoints) || 100}积分`,
            showCancel: false,
            success: () => wx.navigateBack(),
        }))
            .catch(() => this.setData({ submitting: false }));
    },
    onShareAppMessage() { const q = this.data.questionnaire || {}; return { title: q.name || '调查问卷', path: `/pages/questionnaire/questionnaire${q.id ? `?id=${q.id}` : ''}`, imageUrl: q.effectiveImageUrl }; },
    onShareTimeline() { const q = this.data.questionnaire || {}; return { title: q.name || '调查问卷', query: q.id ? `id=${q.id}` : '', imageUrl: q.effectiveImageUrl }; },
});
