package gg.identityv.analysis.application;

import gg.identityv.analysis.domain.AnalysisJob;

import gg.identityv.match.query.UploadSnapshot;

/** 워커에게 분석 요청을 보낸다. 전달이 확인되지 않으면 예외를 던진다. */
public interface AnalysisRequestSender {

    void send(AnalysisJob job, UploadSnapshot upload);
}
