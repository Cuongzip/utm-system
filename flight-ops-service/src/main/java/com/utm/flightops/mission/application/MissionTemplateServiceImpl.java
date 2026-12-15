package com.utm.flightops.mission.application;

import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplateInstantiatePostVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplateListVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplatePostVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplatePutVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplateVm;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class MissionTemplateServiceImpl implements MissionTemplateService {

    private final MissionTemplateUseCase templateUseCase;
    private final MissionTemplateInstantiationUseCase instantiationUseCase;

    public MissionTemplateServiceImpl(
            MissionTemplateUseCase templateUseCase,
            MissionTemplateInstantiationUseCase instantiationUseCase) {
        this.templateUseCase = templateUseCase;
        this.instantiationUseCase = instantiationUseCase;
    }

    @Override
    public MissionTemplateVm createTemplate(MissionTemplatePostVm postVm) {
        return templateUseCase.createTemplate(postVm);
    }

    @Override
    public MissionTemplateListVm getTemplates(
            String category, Boolean published, String search, Integer limit, Integer offset) {
        return templateUseCase.getTemplates(category, published, search, limit, offset);
    }

    @Override
    public MissionTemplateVm getTemplateById(String id) {
        return templateUseCase.getTemplateById(id);
    }

    @Override
    public List<MissionTemplateVm> getTemplateVersions(String id) {
        return templateUseCase.getTemplateVersions(id);
    }

    @Override
    public MissionTemplateVm getTemplateVersion(String id, int version) {
        return templateUseCase.getTemplateVersion(id, version);
    }

    @Override
    public MissionTemplateVm updateTemplate(String id, MissionTemplatePutVm putVm) {
        return templateUseCase.updateTemplate(id, putVm);
    }

    @Override
    public MissionTemplateVm publishTemplate(String id) {
        return templateUseCase.publishTemplate(id);
    }

    @Override
    public MissionTemplateVm unpublishTemplate(String id) {
        return templateUseCase.unpublishTemplate(id);
    }

    @Override
    public void deleteTemplate(String id) {
        templateUseCase.deleteTemplate(id);
    }

    @Override
    public MissionVm instantiateTemplate(String id, MissionTemplateInstantiatePostVm postVm) {
        return instantiationUseCase.instantiateTemplate(id, postVm);
    }
}
