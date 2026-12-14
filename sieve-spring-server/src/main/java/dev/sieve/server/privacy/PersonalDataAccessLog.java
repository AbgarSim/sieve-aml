package dev.sieve.server.privacy;

import dev.sieve.server.config.SieveProperties;
import dev.sieve.server.controller.ScreeningController;
import dev.sieve.server.dto.BatchScreeningResponseDto;
import dev.sieve.server.dto.EntityDto;
import dev.sieve.server.dto.EntityPageDto;
import dev.sieve.server.dto.MatchResultDto;
import dev.sieve.server.dto.ScreeningResponseDto;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Logs every response that hands out a record of a politically exposed person or of a relative or
 * close associate (roadmap 4.6): these people are listed for their role, not for wrongdoing, so who
 * looked them up is kept on record. One line per response on the {@code
 * dev.sieve.personal-data.access} logger with the path, the {@code X-Sieve-Actor} header, the
 * remote address and the record ids (never names). Turn it off with {@code
 * sieve.privacy.access-log=false}.
 */
@ControllerAdvice
public class PersonalDataAccessLog implements ResponseBodyAdvice<Object> {

    /** Logger the access lines are written to, so they can be routed to their own file. */
    public static final String LOGGER = "dev.sieve.personal-data.access";

    private static final Logger access = LoggerFactory.getLogger(LOGGER);
    private static final Set<String> ROLES = Set.of("PEP", "RCA");
    private static final int MAX_IDS = 50;

    private final ObjectProvider<SieveProperties> properties;

    /**
     * Creates the advice.
     *
     * @param properties the privacy settings, read lazily so web test slices without them start
     */
    public PersonalDataAccessLog(ObjectProvider<SieveProperties> properties) {
        this.properties = properties;
    }

    @Override
    public boolean supports(
            MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(
            Object body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response) {
        if (body == null || !enabled()) {
            return body;
        }
        Set<String> ids = new LinkedHashSet<>();
        collect(body, ids);
        if (!ids.isEmpty()) {
            List<String> shown = new ArrayList<>(ids).subList(0, Math.min(ids.size(), MAX_IDS));
            access.info(
                    "Personal data read [path={}, actor={}, remote={}, records={}, ids={}]",
                    request.getURI().getPath(),
                    request.getHeaders().getFirst(ScreeningController.ACTOR_HEADER),
                    request.getRemoteAddress() == null
                            ? null
                            : request.getRemoteAddress().getAddress().getHostAddress(),
                    ids.size(),
                    String.join(",", shown));
        }
        return body;
    }

    private boolean enabled() {
        SieveProperties p = properties == null ? null : properties.getIfAvailable();
        return p == null || p.privacy() == null || p.privacy().accessLog();
    }

    /**
     * Adds the {@code LIST/id} of each PEP or relative record in a response body.
     *
     * @param body the body
     * @param ids where the ids go
     */
    static void collect(Object body, Set<String> ids) {
        if (body instanceof EntityDto e) {
            add(e, ids);
        } else if (body instanceof EntityPageDto page) {
            page.entities().forEach(e -> add(e, ids));
        } else if (body instanceof ScreeningResponseDto s) {
            for (MatchResultDto r : s.results()) {
                add(r.entity(), ids);
            }
        } else if (body instanceof BatchScreeningResponseDto batch) {
            batch.results().forEach(s -> collect(s, ids));
        }
    }

    private static void add(EntityDto e, Set<String> ids) {
        if (e != null && e.topics() != null && e.topics().stream().anyMatch(ROLES::contains)) {
            ids.add(e.listSource() + "/" + e.id());
        }
    }
}
