package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplateListVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplatePostVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplatePutVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplateVm;
import com.utm.flightops.mission.infrastructure.mapper.MissionTemplateMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionTemplate;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionTemplateRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class MissionTemplateUseCase {

    private final MissionTemplateRepository templateRepository;
    private final MissionTemplateMapper templateMapper;

    public MissionTemplateUseCase(
            MissionTemplateRepository templateRepository,
            MissionTemplateMapper templateMapper) {
        this.templateRepository = templateRepository;
        this.templateMapper = templateMapper;
    }

    @Transactional
    public MissionTemplateVm createTemplate(MissionTemplatePostVm postVm) {
        String code;
        if (postVm.code() == null || postVm.code().isBlank()) {
            code = BusinessCodeGenerator.generateUnique(
                    CodePatternRule.MISSION_CODE.withPrefix("TPL"),
                    templateRepository::existsByCode);
        } else {
            code = postVm.code().trim().toUpperCase(Locale.ROOT);
            if (templateRepository.existsByCode(code)) {
                throw new DuplicatedException(MessageCode.TEMPLATE_CODE_ALREADY_EXISTED, "code", code);
            }
        }

        MissionTemplate entity = templateMapper.toEntity(postVm);
        entity.setCode(code);
        entity.setName(postVm.name().trim());
        if (postVm.description() != null) {
            entity.setDescription(postVm.description().trim());
        }
        if (postVm.category() != null && !postVm.category().isBlank()) {
            entity.setCategory(postVm.category().trim().toLowerCase(Locale.ROOT));
        }
        entity.setVersion(1);
        entity.setIsLatest(true);
        entity.setUsageCount(0);
        entity.setIsPublished(false);

        return templateMapper.toVm(templateRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public MissionTemplateListVm getTemplates(
            String category, Boolean published, String search, Integer limit, Integer offset) {
        Specification<MissionTemplate> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isTrue(root.get("isLatest")));

            if (category != null && !category.isBlank()) {
                predicates.add(cb.equal(cb.lower(root.get("category")), category.trim().toLowerCase(Locale.ROOT)));
            }
            if (published != null) {
                predicates.add(cb.equal(root.get("isPublished"), published));
            }
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern),
                        cb.like(cb.lower(root.get("code")), pattern)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        if (limit != null && limit <= 0) {
            List<MissionTemplate> all = templateRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn"));
            return MissionTemplateListVm.of(templateMapper.toVmList(all), all.size());
        }

        int pageSize = (limit != null && limit > 0) ? limit : 20;
        int pageOffset = offset != null ? Math.max(0, offset) : 0;
        Pageable pageable = PageRequest.of(pageOffset / pageSize, pageSize, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<MissionTemplate> page = templateRepository.findAll(spec, pageable);
        return MissionTemplateListVm.of(templateMapper.toVmList(page.getContent()), page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public MissionTemplateVm getTemplateById(String id) {
        return templateMapper.toVm(findLatestTemplateOrThrow(id));
    }

    @Transactional(readOnly = true)
    public List<MissionTemplateVm> getTemplateVersions(String id) {
        MissionTemplate latest = findLatestTemplateOrThrow(id);
        return templateMapper.toVmList(templateRepository.findByCodeOrderByVersionDesc(latest.getCode()));
    }

    @Transactional(readOnly = true)
    public MissionTemplateVm getTemplateVersion(String id, int version) {
        MissionTemplate latest = findLatestTemplateOrThrow(id);
        MissionTemplate target = templateRepository.findByCodeAndVersion(latest.getCode(), version)
                .orElseThrow(() -> new NotFoundException(MessageCode.TEMPLATE_VERSION_NOT_FOUND, "version", version));
        return templateMapper.toVm(target);
    }

    @Transactional
    public MissionTemplateVm updateTemplate(String id, MissionTemplatePutVm putVm) {
        MissionTemplate existing = findLatestTemplateOrThrow(id);
        existing.setIsLatest(false);
        templateRepository.saveAndFlush(existing);

        MissionTemplate nextVersion = new MissionTemplate();
        nextVersion.setCode(existing.getCode());
        nextVersion.setName(putVm.name() != null && !putVm.name().isBlank() ? putVm.name().trim() : existing.getName());
        nextVersion.setDescription(putVm.description() != null ? putVm.description().trim() : existing.getDescription());
        nextVersion.setCategory(putVm.category() != null && !putVm.category().isBlank()
                ? putVm.category().trim().toLowerCase(Locale.ROOT)
                : existing.getCategory());
        nextVersion.setTags(putVm.tags() != null ? putVm.tags() : existing.getTags());
        nextVersion.setVariables(putVm.variables() != null ? putVm.variables() : existing.getVariables());
        nextVersion.setBlueprint(putVm.blueprint() != null ? putVm.blueprint() : existing.getBlueprint());
        nextVersion.setVersion(existing.getVersion() + 1);
        nextVersion.setIsLatest(true);
        nextVersion.setPreviousVersionId(existing.getId());
        nextVersion.setChangelog(putVm.changelog());
        nextVersion.setUsageCount(existing.getUsageCount());
        nextVersion.setIsPublished(existing.getIsPublished());
        nextVersion.setPublishedAt(existing.getPublishedAt());

        return templateMapper.toVm(templateRepository.save(nextVersion));
    }

    @Transactional
    public MissionTemplateVm publishTemplate(String id) {
        MissionTemplate template = findLatestTemplateOrThrow(id);
        template.setIsPublished(true);
        template.setPublishedAt(ZonedDateTime.now());
        return templateMapper.toVm(templateRepository.save(template));
    }

    @Transactional
    public MissionTemplateVm unpublishTemplate(String id) {
        MissionTemplate template = findLatestTemplateOrThrow(id);
        template.setIsPublished(false);
        template.setPublishedAt(null);
        return templateMapper.toVm(templateRepository.save(template));
    }

    @Transactional
    public void deleteTemplate(String id) {
        MissionTemplate latest = findLatestTemplateOrThrow(id);
        List<MissionTemplate> allVersions = templateRepository.findByCodeOrderByVersionDesc(latest.getCode());
        boolean anyUsed = (latest.getUsageCount() != null && latest.getUsageCount() > 0)
                || allVersions.stream().anyMatch(v -> v.getUsageCount() != null && v.getUsageCount() > 0);
        if (anyUsed) {
            throw new BadRequestException(MessageCode.TEMPLATE_IN_USE_CANNOT_DELETE);
        }
        templateRepository.deleteAll(allVersions);
    }

    MissionTemplate findLatestTemplateOrThrow(String idOrCode) {
        Optional<MissionTemplate> directLatest = templateRepository.findByIdAndIsLatestTrue(idOrCode);
        if (directLatest.isPresent()) {
            return directLatest.get();
        }
        Optional<MissionTemplate> anyById = templateRepository.findById(idOrCode);
        if (anyById.isPresent()) {
            return templateRepository.findByCodeAndIsLatestTrue(anyById.get().getCode())
                    .orElse(anyById.get());
        }
        return templateRepository.findByCodeAndIsLatestTrue(idOrCode.toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new NotFoundException(MessageCode.TEMPLATE_NOT_FOUND, "id", idOrCode));
    }
}
