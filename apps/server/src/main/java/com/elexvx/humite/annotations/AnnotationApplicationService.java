package com.elexvx.humite.annotations;

import com.elexvx.humite.annotations.AnnotationRepository.Annotation;
import com.elexvx.humite.annotations.AnnotationRepository.AnnotationStyle;
import com.elexvx.humite.annotations.AnnotationRepository.AnnotationType;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnnotationApplicationService {
    private final AnnotationRepository annotations;

    public AnnotationApplicationService(AnnotationRepository annotations) {
        this.annotations = annotations;
    }

    @Transactional(rollbackFor = Exception.class)
    public Annotation create(UUID userId, UUID bookId, AnnotationType type, String locator, String quote, String note,
                             AnnotationStyle style, String color) {
        return annotations.create(userId, bookId, type, locator, quote, note, style, color);
    }
}
