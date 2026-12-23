package org.apache.fineract.selfservice.notification;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.template.domain.Template;
import org.apache.fineract.template.domain.TemplateEntity;
import org.apache.fineract.template.domain.TemplateMapper;
import org.apache.fineract.template.domain.TemplateRepository;
import org.apache.fineract.template.domain.TemplateType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class SelfServiceTemplateService {

  // Inject the core Fineract repository instead of a custom one
  private static final Pattern PLACEHOLDER = Pattern.compile("\\$?\\{([^{}]+)\\}");

  private final TemplateRepository templateRepository;

  /**
   * Merges the template {@code SELF_SERVICE_<TYPE>_<CHANNEL>} with {@code params}.
   *
   * <p>Locale support: when {@code params} carries a {@code locale} (e.g. {@code es_MX}, {@code
   * en}), a language specific variant {@code SELF_SERVICE_<TYPE>_<CHANNEL>_<LANG>} (e.g. {@code
   * ..._EN}) is preferred and the unsuffixed template is the fallback. Templates without a variant
   * behave exactly as before.
   */
  @Transactional(readOnly = true)
  public String mergeTemplate(
      SelfServiceNotificationEvent.Type type, String channel, Map<String, Object> params) {
    String templateName = "SELF_SERVICE_" + type.name() + "_" + channel;
    List<String> candidateNames = candidateTemplateNames(templateName, params);

    // Fetch all templates for CLIENT entity (0) and SMS type (0).
    // We use this combination because EMAIL is commented out in Fineract's TemplateType enum.
    // We then filter by our unique template name in Java.
    List<Template> templates =
        templateRepository.findByEntityAndType(TemplateEntity.CLIENT, TemplateType.SMS);

    Optional<Template> templateOpt = Optional.empty();
    for (String candidate : candidateNames) {
      templateOpt = templates.stream().filter(t -> candidate.equals(t.getName())).findFirst();
      if (templateOpt.isPresent()) {
        break;
      }
    }

    if (templateOpt.isEmpty()) {
      log.warn("Template not found for name: {}. Using default message.", templateName);
      return getDefaultMessage(type, channel);
    }

    Template template = templateOpt.get();

    return mergeTemplateText(template.getText(), template.getMappers(), params);
  }

  /** Language specific name first (if the locale is known), then the base name. */
  static List<String> candidateTemplateNames(String baseName, Map<String, Object> params) {
    Object locale = params != null ? params.get("locale") : null;
    if (locale != null) {
      String language = locale.toString().trim().split("[_-]", -1)[0];
      if (!language.isEmpty()) {
        return List.of(baseName + "_" + language.toUpperCase(Locale.ROOT), baseName);
      }
    }
    return List.of(baseName);
  }

  private String mergeTemplateText(
      String templateText, Iterable<TemplateMapper> mappers, Map<String, Object> params) {
    if (templateText == null) {
      return "";
    }

    if (params == null) {
      params = Map.of();
    }
    Map<String, Object> values = new HashMap<>();
    if (mappers != null && mappers.iterator().hasNext()) {
      for (TemplateMapper mapper : mappers) {
        String key = mapper.getMapperkey();
        values.put(key, params.get(key));
      }
    } else {
      values.putAll(params);
    }

    // Replace only placeholders in the original template. Values may themselves contain braces.
    Matcher matcher = PLACEHOLDER.matcher(templateText);
    StringBuilder result = new StringBuilder();
    while (matcher.find()) {
      String key = matcher.group(1);
      if (values.containsKey(key)) {
        Object value = values.get(key);
        matcher.appendReplacement(
            result, Matcher.quoteReplacement(value == null ? "" : value.toString()));
      }
    }
    matcher.appendTail(result);
    return result.toString();
  }

  private String getDefaultMessage(SelfServiceNotificationEvent.Type type, String channel) {
    return "Notification for event: " + type.name() + " via " + channel;
  }
}
