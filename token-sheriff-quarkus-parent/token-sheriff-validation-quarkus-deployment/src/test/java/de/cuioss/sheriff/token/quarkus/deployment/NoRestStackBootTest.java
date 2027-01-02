/*
 * Copyright © 2025-present CUI-OpenSource-Software (info@cuioss.de)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.cuioss.sheriff.token.quarkus.deployment;

import de.cuioss.sheriff.token.quarkus.deployment.norest.NoRestStackApplication;
import io.quarkus.bootstrap.app.CuratedApplication;
import io.quarkus.bootstrap.app.QuarkusBootstrap;
import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.bootstrap.resolver.AppModelResolverException;
import io.quarkus.bootstrap.resolver.BootstrapAppModelResolver;
import io.quarkus.bootstrap.resolver.maven.MavenArtifactResolver;
import io.quarkus.bootstrap.workspace.ArtifactSources;
import io.quarkus.bootstrap.workspace.SourceDir;
import io.quarkus.bootstrap.workspace.WorkspaceModule;
import io.quarkus.bootstrap.workspace.WorkspaceModuleId;
import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.maven.dependency.ResolvedDependency;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.Writer;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Instant;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Builds and starts an application whose only dependency is the runtime artifact of this extension.
 * <p>
 * A {@code QuarkusExtensionTest} cannot show what such an application gets: it runs with the class path of this
 * module, which holds RESTEasy in the test scope. This class resolves the dependencies of a consumer instead,
 * builds the production application from them alone and starts it in a JVM of its own.
 */
@Tag("quarkus-boot")
@DisplayName("An application without a REST stack")
class NoRestStackBootTest {

    private static final String ISSUER = "https://test-auth.example.com";
    private static final long START_LIMIT_SECONDS = 90;

    @TempDir
    static Path directory;

    private static Set<String> dependencies;
    private static int exitCode;
    private static String output;

    @BeforeAll
    static void buildAndStart() throws Exception {
        Path classes = applicationClasses();
        ApplicationModel model = consumerModel(classes);
        dependencies = model.getRuntimeDependencies().stream()
                .map(dependency -> dependency.getGroupId() + ":" + dependency.getArtifactId())
                .collect(Collectors.toCollection(TreeSet::new));
        Path jar = build(classes, model);

        Path log = directory.resolve("application.log");
        ProcessBuilder start = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-jar", jar.toString()).directory(directory.toFile()).redirectErrorStream(true)
                .redirectOutput(log.toFile());
        // Both would override the configuration the application is built with
        start.environment().keySet().removeIf(name -> name.startsWith("QUARKUS_") || name.startsWith("SHERIFF_"));
        Process process = start.start();
        boolean ended;
        try {
            ended = process.waitFor(START_LIMIT_SECONDS, TimeUnit.SECONDS);
        } finally {
            process.destroyForcibly().waitFor();
        }
        output = Files.readString(log);
        assertTrue(ended, () -> "the application must end by itself, but wrote: " + output);
        exitCode = process.exitValue();
    }

    @Test
    @DisplayName("Should get the JAX-RS API from the extension, and no implementation of it")
    void shouldBringTheApiAlone() {
        List<String> restStacks = dependencies.stream()
                .filter(name -> name.startsWith("org.jboss.resteasy:") || name.startsWith("io.quarkus.resteasy.reactive:")
                        || name.startsWith("io.quarkus:quarkus-rest"))
                .toList();

        assertAll(
                () -> assertEquals(List.of(), restStacks, "this test shows nothing with a REST stack"),
                () -> assertTrue(dependencies.contains("jakarta.ws.rs:jakarta.ws.rs-api"),
                        () -> "the main code of the extension uses the JAX-RS API, resolved were: " + dependencies));
    }

    @Test
    @DisplayName("Should start and validate a token through the injected validator")
    void shouldValidateToken() {
        assertAll(
                () -> assertEquals(0, exitCode, () -> "the application must end regularly, but wrote: " + output),
                () -> assertTrue(output.contains(NoRestStackApplication.OUTCOME + "validated alice"), output),
                () -> assertTrue(output.contains(NoRestStackApplication.OUTCOME + "health 200"), output));
    }

    @Test
    @DisplayName("Should run a @BearerAuth method for a valid token only")
    void shouldProtectBearerAuthMethod() {
        assertAll(
                () -> assertTrue(output.contains(NoRestStackApplication.OUTCOME + "without token: 500, runs: 0"), output),
                () -> assertTrue(output.contains(NoRestStackApplication.OUTCOME + "with altered token: 500, runs: 0"),
                        output),
                () -> assertTrue(output.contains("jakarta.ws.rs.ext.RuntimeDelegate"),
                        () -> "the refusal must fail for the missing JAX-RS implementation, but wrote: " + output),
                () -> assertTrue(output.contains(NoRestStackApplication.OUTCOME + "with token: 200, runs: 1"), output));
    }

    @Test
    @DisplayName("Should refuse a @BearerAuth method where the request was not handed to CDI")
    void shouldRefuseWithoutRequestContext() {
        assertTrue(output.contains(NoRestStackApplication.OUTCOME + "with token on a plain route: 500, runs: 1"), output);
    }

    /** The class and resource directory of the application, as a build of the consumer leaves it. */
    private static Path applicationClasses() throws IOException, URISyntaxException, GeneralSecurityException {
        Path classes = directory.resolve("classes");
        String packagePath = NoRestStackApplication.class.getPackageName().replace('.', '/');
        Path target = Files.createDirectories(classes.resolve(packagePath));
        Path compiled = Path.of(NoRestStackApplication.class.getResource("").toURI());
        try (Stream<Path> files = Files.list(compiled)) {
            for (Path file : files.toList()) {
                Files.copy(file, target.resolve(file.getFileName()));
            }
        }

        KeyPair keys = BootTestTokens.generateKeys();
        long now = Instant.now().getEpochSecond();
        Properties configuration = new Properties();
        configuration.setProperty("quarkus.http.port", "0");
        configuration.setProperty("sheriff.token.issuers.default.issuer-identifier", ISSUER);
        configuration.setProperty("sheriff.token.issuers.default.enabled", "true");
        configuration.setProperty("sheriff.token.issuers.default.audience-validation-disabled", "true");
        configuration.setProperty("sheriff.token.issuers.default.jwks.content", BootTestTokens.jwks(keys));
        configuration.setProperty(NoRestStackApplication.TOKEN, BootTestTokens.sign(BootTestTokens.signingKey(keys), """
                {"alg":"RS256","typ":"at+jwt","kid":"%s"}""".formatted(BootTestTokens.KEY_ID), """
                {"iss":"%s","sub":"alice","aud":"boot-test","azp":"boot-test","iat":%d,"exp":%d,"jti":"no-rest"}"""
                .formatted(ISSUER, now, now + 600)));
        try (Writer writer = Files.newBufferedWriter(classes.resolve("application.properties"))) {
            configuration.store(writer, null);
        }
        return classes;
    }

    /**
     * Resolves a module that imports the Quarkus platform and depends on the runtime artifact of this extension.
     * The artifacts of this repository come from the running build, each with the dependencies of its own POM.
     */
    private static ApplicationModel consumerModel(Path classes) throws AppModelResolverException, IOException {
        MavenArtifactResolver resolver = MavenArtifactResolver.builder().setWorkspaceDiscovery(true)
                .setCurrentProject(Path.of("").toAbsolutePath().toString()).build();
        String version = resolver.getMavenContext().getCurrentProject().getVersion();
        SourceDir sources = SourceDir.of(Files.createDirectories(directory.resolve("sources")), classes);
        WorkspaceModule consumer = WorkspaceModule.builder()
                .setModuleId(WorkspaceModuleId.of("com.example", "no-rest-stack", "1.0"))
                .setModuleDir(directory)
                .setBuildDir(directory)
                .addArtifactSources(ArtifactSources.main(sources, sources))
                .addDependencyConstraint(Dependency.pomImport("io.quarkus", "quarkus-bom", Version.getVersion()))
                .addDependency(Dependency.of("de.cuioss.sheriff.token", "token-sheriff-validation-quarkus", version))
                .build();
        return new BootstrapAppModelResolver(resolver).resolveModel(consumer);
    }

    private static Path build(Path classes, ApplicationModel model) throws Exception {
        try (CuratedApplication application = QuarkusBootstrap.builder()
                .setApplicationRoot(classes)
                .setProjectRoot(directory)
                .setTargetDirectory(Files.createDirectories(directory.resolve("target")))
                .setBaseName("no-rest-stack")
                .setMode(QuarkusBootstrap.Mode.PROD)
                .setIsolateDeployment(true)
                .setExistingModel(model)
                .setBaseClassLoader(new ConsumerClassLoader(model))
                .build().bootstrap()) {
            return application.createAugmentor().createProductionApplication().getJar().getPath();
        }
    }

    /**
     * The class path of this test, reduced to what the application resolved. The class loaders of the Quarkus build
     * ask their parent as well, so a library of the test scope would otherwise hide that the application lacks it.
     */
    private static final class ConsumerClassLoader extends ClassLoader {

        private final Set<Path> visible;

        ConsumerClassLoader(ApplicationModel model) {
            super(NoRestStackBootTest.class.getClassLoader());
            visible = model.getDependencies().stream()
                    .map(ResolvedDependency::getResolvedPaths)
                    .flatMap(paths -> paths.stream())
                    .map(Path::toAbsolutePath)
                    .collect(Collectors.toSet());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            try {
                return ClassLoader.getPlatformClassLoader().loadClass(name);
            } catch (ClassNotFoundException _) {
                if (getResource(name.replace('.', '/') + ".class") == null) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        }

        @Override
        public URL getResource(String name) {
            try {
                Enumeration<URL> resources = getResources(name);
                return resources.hasMoreElements() ? resources.nextElement() : null;
            } catch (IOException _) {
                return null;
            }
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            return Collections.enumeration(Collections.list(super.getResources(name)).stream().filter(this::isVisible)
                    .toList());
        }

        private boolean isVisible(URL resource) {
            if ("jrt".equals(resource.getProtocol())) {
                return true;
            }
            try {
                URLConnection connection = resource.openConnection();
                URI location = connection instanceof JarURLConnection jar ? jar.getJarFileURL().toURI() : resource.toURI();
                Path path = Path.of(location);
                return visible.stream().anyMatch(path::startsWith);
            } catch (IOException | URISyntaxException _) {
                return false;
            }
        }
    }
}
