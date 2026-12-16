package com.utm.starter.openapi;

import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Constructor;
import java.lang.reflect.Parameter;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

public final class OpenApiControllerMockRegistrar implements BeanDefinitionRegistryPostProcessor {

    private final String basePackage;
    private final Function<Class<?>, Object> mockFactory;

    public OpenApiControllerMockRegistrar(String basePackage, Function<Class<?>, Object> mockFactory) {
        this.basePackage = basePackage;
        this.mockFactory = mockFactory;
    }

    @Override
    public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) throws BeansException {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));

        Set<Class<?>> registeredMockTypes = new HashSet<>();
        for (BeanDefinition candidate : scanner.findCandidateComponents(basePackage)) {
            String className = candidate.getBeanClassName();
            if (className == null) {
                continue;
            }
            Class<?> controllerClass = ClassUtils.resolveClassName(className, ClassUtils.getDefaultClassLoader());
            Constructor<?> constructor = selectPrimaryConstructor(controllerClass);
            if (constructor == null) {
                continue;
            }
            for (Parameter param : constructor.getParameters()) {
                if (param.isAnnotationPresent(Value.class)) {
                    continue;
                }
                Class<?> depType = param.getType();
                if (!shouldRegisterMock(depType) || !registeredMockTypes.add(depType)) {
                    continue;
                }
                registerMockBean(registry, depType);
            }
        }
    }

    private static Constructor<?> selectPrimaryConstructor(Class<?> controllerClass) {
        Constructor<?>[] constructors = controllerClass.getDeclaredConstructors();
        if (constructors.length == 0) {
            return null;
        }
        if (constructors.length == 1) {
            return constructors[0];
        }
        for (Constructor<?> ctor : constructors) {
            if (ctor.isAnnotationPresent(Autowired.class)) {
                return ctor;
            }
        }
        return java.util.Arrays.stream(constructors)
                .max(Comparator.comparingInt(Constructor::getParameterCount))
                .orElse(constructors[0]);
    }

    private static boolean shouldRegisterMock(Class<?> type) {
        if (type.isPrimitive() || type.isArray() || type.isEnum()) {
            return false;
        }
        String name = type.getName();
        if (name.startsWith("java.") && !name.equals("java.time.Clock")) {
            return false;
        }
        if (name.startsWith("com.fasterxml.jackson.") || name.startsWith("tools.jackson.")) {
            return false;
        }
        if (name.startsWith("org.springframework.context.")
                || name.startsWith("org.springframework.core.")
                || name.startsWith("org.springframework.beans.")) {
            return false;
        }
        return true;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void registerMockBean(BeanDefinitionRegistry registry, Class<?> depType) {
        String beanName = "openApiExportMock$" + depType.getName();
        if (registry.containsBeanDefinition(beanName)) {
            return;
        }
        RootBeanDefinition definition = new RootBeanDefinition(depType);
        definition.setInstanceSupplier(() -> mockFactory.apply(depType));
        definition.setPrimary(true);
        registry.registerBeanDefinition(beanName, definition);
    }
}
