package com.elexvx.humite.ingestion.upload;

import com.elexvx.humite.config.HumiteProperties;

/** Outbound port for reading effective AI settings during upload processing. */
public interface UploadAiSettingsPort {
    HumiteProperties.Ai effective();
}
