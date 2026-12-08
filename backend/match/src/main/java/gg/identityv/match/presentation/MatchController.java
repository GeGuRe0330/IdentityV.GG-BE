package gg.identityv.match.presentation;

import gg.identityv.common.security.CurrentUserProvider;
import gg.identityv.match.application.UploadService;
import gg.identityv.match.application.dto.VideoFile;
import gg.identityv.match.presentation.dto.UploadRequest;
import gg.identityv.match.presentation.dto.UploadResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/matches")
@RequiredArgsConstructor
public class MatchController {

    private final UploadService uploadService;
    private final CurrentUserProvider currentUserProvider;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public UploadResponse upload(@RequestPart("video") MultipartFile video, @ModelAttribute UploadRequest request) {
        VideoFile file = new VideoFile(video.getOriginalFilename(), video.getSize(), video::getInputStream);
        return UploadResponse.from(
                uploadService.upload(currentUserProvider.current(), request.toDeclaredMatch(), file));
    }
}
