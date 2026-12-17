package dev.sieve.server.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Keeps the Spring server's routes in step with {@code docs/api/routes.tsv}, the table both servers
 * are checked against, so a gap between the two servers is always written down.
 */
class ApiRoutesTest {

    static Set<String> documentedRoutes(String column) throws IOException {
        Path table = Path.of("..", "docs", "api", "routes.tsv");
        int index = "spring".equals(column) ? 2 : 3;
        Set<String> routes = new TreeSet<>();
        for (String line : Files.readAllLines(table)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] cells = line.split("\t");
            if ("yes".equals(cells[index].strip())) {
                routes.add(cells[0].strip() + " " + cells[1].strip());
            }
        }
        return routes;
    }

    @Test
    void shouldServeExactlyTheRoutesTheTableListsForSpring() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<String> served = new TreeSet<>();
        for (BeanDefinition definition :
                scanner.findCandidateComponents("dev.sieve.server.controller")) {
            Class<?> controller = Class.forName(definition.getBeanClassName());
            RequestMapping base =
                    AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
            String prefix = base == null || base.path().length == 0 ? "" : base.path()[0];
            for (Method method : controller.getDeclaredMethods()) {
                RequestMapping mapping =
                        AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) {
                    continue;
                }
                String path = mapping.path().length == 0 ? "" : mapping.path()[0];
                for (var verb : mapping.method()) {
                    served.add(verb.name() + " " + prefix + path);
                }
            }
        }

        assertThat(served).containsExactlyElementsOf(documentedRoutes("spring"));
    }
}
