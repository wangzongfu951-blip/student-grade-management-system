package edu.grades.identity;

import edu.grades.platform.Actor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/** 在控制器参数绑定前认证，身份参数只从服务端获取。 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class IdentityMvcConfiguration implements WebMvcConfigurer {
    private static final String ACTOR_ATTRIBUTE = IdentityMvcConfiguration.class.getName() + ".actor";

    private final SessionService sessions;

    IdentityMvcConfiguration(SessionService sessions) {
        this.sessions = sessions;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                // 浏览器回退时不得从 HTTP 缓存还原个人成绩。
                response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
                boolean login = "POST".equals(request.getMethod())
                        && request.getRequestURI().equals(request.getContextPath() + "/api/auth/login");
                if (!login) {
                    Actor actor = sessions.requireActor(AuthController.sessionToken(request));
                    request.setAttribute(ACTOR_ATTRIBUTE, actor);
                }
                return true;
            }
        }).addPathPatterns("/api/**");
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.getParameterType() == Actor.class;
            }

            @Override
            public Actor resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                         NativeWebRequest request, WebDataBinderFactory binderFactory) {
                Object actor = request.getAttribute(ACTOR_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
                if (actor instanceof Actor authenticated) {
                    return authenticated;
                }
                throw SessionService.unauthenticated();
            }
        });
    }
}
