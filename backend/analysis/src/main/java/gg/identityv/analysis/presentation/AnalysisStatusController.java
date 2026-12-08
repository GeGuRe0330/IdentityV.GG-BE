package gg.identityv.analysis.presentation;

import gg.identityv.analysis.application.AnalysisStatus;
import gg.identityv.analysis.application.AnalysisStatusService;
import gg.identityv.common.security.CurrentUserProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches")
@RequiredArgsConstructor
public class AnalysisStatusController {

    private final AnalysisStatusService analysisStatusService;
    private final CurrentUserProvider currentUserProvider;

    @GetMapping("/{matchId}/status")
    public AnalysisStatus status(@PathVariable Long matchId) {
        return analysisStatusService.status(currentUserProvider.current(), matchId);
    }
}
