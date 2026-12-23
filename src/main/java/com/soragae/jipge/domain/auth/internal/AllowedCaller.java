package com.soragae.jipge.domain.auth.internal;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 내부 API 메서드를 호출할 수 있는 서비스를 지정한다. {@link ServiceTokenInterceptor}가 검사한다.
 *
 * <p>{@code /internal/**}의 메서드에 이 표시가 없으면 호출을 거부하므로, 새 내부 API를 만들 때 빠뜨려도 열리지 않는다.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AllowedCaller {

	ServiceCaller value();

}
