package dev.vitacatalog.catalog.registry;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.vitacatalog.catalog.api.model.AttributeDefinition;
import dev.vitacatalog.catalog.api.model.AttributeDefinitionCreate;
import dev.vitacatalog.catalog.api.model.AttributeDefinitionPage;
import dev.vitacatalog.catalog.api.model.AttributeDefinitionUpdate;
import dev.vitacatalog.catalog.api.model.FieldError;
import dev.vitacatalog.catalog.web.ApiException;
import dev.vitacatalog.catalog.web.Cursors;
import dev.vitacatalog.catalog.web.ETags;
import dev.vitacatalog.catalog.web.ProblemType;
import tools.jackson.databind.json.JsonMapper;

/** The attribute registry: rules from docs/catalog-domain-model.md, "Attribute registry". */
@Service
public class AttributeDefinitionService {

	private final AttributeDefinitionRepository repository;

	private final AttributeUsage usage;

	private final AttributeValueValidator valueValidator;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	AttributeDefinitionService(AttributeDefinitionRepository repository, AttributeUsage usage,
			AttributeValueValidator valueValidator, JsonMapper jsonMapper, Clock clock) {
		this.repository = repository;
		this.usage = usage;
		this.valueValidator = valueValidator;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public AttributeDefinitionPage list(dev.vitacatalog.catalog.api.model.AttributeLevel level,
			dev.vitacatalog.catalog.api.model.RegistryStatus status, int limit, String cursor) {
		String after = Cursors.decode(cursor);
		List<AttributeDefinitionEntity> rows = repository.page(RegistryMapper.fromApi(level), RegistryMapper.fromApi(status),
				after, Limit.of(limit + 1));
		boolean more = rows.size() > limit;
		List<AttributeDefinitionEntity> page = more ? rows.subList(0, limit) : rows;
		return new AttributeDefinitionPage(page.stream().map(RegistryMapper::toApi).toList())
			.nextCursor(more ? Cursors.encode(page.getLast().getCode()) : null);
	}

	@Transactional(readOnly = true)
	public AttributeDefinition get(String code) {
		return RegistryMapper.toApi(find(code));
	}

	@Transactional
	public AttributeDefinition create(AttributeDefinitionCreate request) {
		if (repository.existsById(request.getCode())) {
			throw new ApiException(ProblemType.CODE_TAKEN, "An attribute definition with this code exists");
		}
		AttributeDataType dataType = RegistryMapper.fromApi(request.getDataType());
		AttributeConstraintsValue constraints = RegistryMapper.fromApi(request.getConstraints());
		List<String> allowedValues = request.getAllowedValues() == null ? null : List.copyOf(request.getAllowedValues());
		validateShape(dataType, request.getUnit(), allowedValues, constraints);

		var entity = new AttributeDefinitionEntity(request.getCode(), dataType, RegistryMapper.fromApi(request.getLevel()),
				request.getUnit(), clock.instant());
		entity.edit(request.getLabel(), allowedValues, constraints, request.getFilterable(), request.getSearchable(),
				clock.instant());
		return RegistryMapper.toApi(repository.saveAndFlush(entity));
	}

	@Transactional
	public AttributeDefinition update(String code, String ifMatch, AttributeDefinitionUpdate request) {
		AttributeDefinitionEntity entity = find(code);
		ETags.requireMatch(ifMatch, entity.getVersion());

		AttributeConstraintsValue constraints = RegistryMapper.fromApi(request.getConstraints());
		List<String> allowedValues = request.getAllowedValues() == null ? null : List.copyOf(request.getAllowedValues());
		validateShape(entity.getDataType(), entity.getUnit(), allowedValues, constraints);

		boolean rulesChanged = !Objects.equals(allowedValues, entity.getAllowedValues())
				|| !Objects.equals(constraints, entity.getConstraints());
		if (rulesChanged) {
			refuseIfStoredValuesBreak(entity, allowedValues, constraints);
		}
		entity.edit(request.getLabel(), allowedValues, constraints, request.getFilterable(), request.getSearchable(),
				clock.instant());
		return RegistryMapper.toApi(repository.saveAndFlush(entity));
	}

	@Transactional
	public AttributeDefinition deprecate(String code, String ifMatch) {
		AttributeDefinitionEntity entity = find(code);
		ETags.requireMatch(ifMatch, entity.getVersion());
		entity.deprecate(clock.instant());
		return RegistryMapper.toApi(repository.saveAndFlush(entity));
	}

	@Transactional
	public void delete(String code, String ifMatch) {
		AttributeDefinitionEntity entity = find(code);
		ETags.requireMatch(ifMatch, entity.getVersion());
		if (usage.isListedByAnyProductType(code) || usage.hasStoredValues(code)) {
			throw new ApiException(ProblemType.IN_USE, "The attribute is listed by a product type or has stored values; deprecate it instead");
		}
		repository.delete(entity);
	}

	private AttributeDefinitionEntity find(String code) {
		return repository.findById(code).orElseThrow(() -> ApiException.notFound("Attribute definition"));
	}

	/** Cross-field rules the JSON schema can't express. */
	private static void validateShape(AttributeDataType dataType, String unit, List<String> allowedValues,
			AttributeConstraintsValue constraints) {
		List<FieldError> errors = new ArrayList<>();
		if (unit != null && !dataType.isNumeric()) {
			errors.add(ApiException.fieldError("/unit", "not-applicable", "A unit is only allowed for integer and decimal"));
		}
		if (dataType == AttributeDataType.ENUM && allowedValues == null) {
			errors.add(ApiException.fieldError("/allowedValues", "required", "Required for enum attributes"));
		}
		if (allowedValues != null && dataType != AttributeDataType.ENUM && dataType != AttributeDataType.STRING_LIST) {
			errors.add(ApiException.fieldError("/allowedValues", "not-applicable", "Only allowed for enum and string_list"));
		}
		if (constraints != null) {
			if ((constraints.min() != null || constraints.max() != null) && !dataType.isNumeric()) {
				errors.add(ApiException.fieldError("/constraints", "not-applicable", "min and max only apply to numbers"));
			}
			if ((constraints.maxLength() != null || constraints.pattern() != null) && !dataType.isText()) {
				errors.add(ApiException.fieldError("/constraints", "not-applicable",
						"maxLength and pattern only apply to string and string_list"));
			}
			if (constraints.min() != null && constraints.max() != null && constraints.min().compareTo(constraints.max()) > 0) {
				errors.add(ApiException.fieldError("/constraints/min", "invalid-range", "min must not be greater than max"));
			}
			if (constraints.pattern() != null) {
				try {
					Pattern.compile(constraints.pattern());
				}
				catch (PatternSyntaxException ex) {
					// The exception message quotes the pattern, so it is not passed on.
					errors.add(ApiException.fieldError("/constraints/pattern", "invalid-pattern", "Not a valid regular expression"));
				}
			}
		}
		if (!errors.isEmpty()) {
			throw ApiException.validation(errors);
		}
	}

	/** Stored values are never silently invalidated (domain model, "Registry evolution"). */
	private void refuseIfStoredValuesBreak(AttributeDefinitionEntity entity, List<String> allowedValues,
			AttributeConstraintsValue constraints) {
		Map<String, Integer> brokenByPointer = new LinkedHashMap<>();
		for (String json : usage.distinctStoredValues(entity.getCode(), entity.getLevel())) {
			valueValidator.check(jsonMapper.readTree(json), entity.getDataType(), allowedValues, constraints)
				.map(AttributeDefinitionService::pointerFor)
				.ifPresent(pointer -> brokenByPointer.merge(pointer, 1, Integer::sum));
		}
		if (!brokenByPointer.isEmpty()) {
			List<FieldError> errors = brokenByPointer.entrySet()
				.stream()
				.map(e -> ApiException.fieldError(e.getKey(), "breaks-stored-values",
						e.getValue() + " distinct stored value(s) would no longer be valid"))
				.toList();
			throw new ApiException(ProblemType.DEFINITION_CHANGE_CONFLICTS_WITH_DATA, null, errors);
		}
	}

	/** Which part of the change a failed rule points at. Type mismatches can't come from an edit. */
	private static String pointerFor(String reason) {
		return switch (reason) {
			case AttributeValueValidator.NOT_ALLOWED_VALUE -> "/allowedValues";
			case AttributeValueValidator.OUT_OF_RANGE -> "/constraints";
			case AttributeValueValidator.TOO_LONG -> "/constraints/maxLength";
			case AttributeValueValidator.PATTERN_MISMATCH, AttributeValueValidator.PATTERN_TIMEOUT -> "/constraints/pattern";
			default -> null;
		};
	}

	/** For product types (same package): definitions by code, for those of the given codes that exist. */
	@Transactional(readOnly = true)
	Map<String, AttributeDefinitionEntity> findAll(Set<String> codes) {
		Map<String, AttributeDefinitionEntity> byCode = new LinkedHashMap<>();
		repository.findAllById(codes).forEach(d -> byCode.put(d.getCode(), d));
		return byCode;
	}

}
