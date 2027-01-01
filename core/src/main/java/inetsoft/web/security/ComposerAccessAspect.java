/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.web.security;

import inetsoft.sree.security.*;
import inetsoft.sree.security.SecurityException;
import inetsoft.util.*;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.security.Principal;
import java.util.Arrays;

/**
 * Aspect that refuses a request to a handler annotated with {@link RequiresComposerAccess} when
 * the user has no access to the dashboard composer. It is ordered before the aspects that send
 * commands to the client or change the runtime viewsheet, so a refused request has no effect.
 */
@Component
@Aspect
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ComposerAccessAspect {
   @Autowired
   public ComposerAccessAspect(SecurityEngine securityEngine) {
      this.securityEngine = securityEngine;
   }

   /**
    * Authorizes access to the annotated method.
    *
    * @param joinPoint the method join point.
    *
    * @throws Throwable if the access is refused or the method invocation failed.
    */
   @Around("(@within(inetsoft.web.security.RequiresComposerAccess) || " +
      "@annotation(inetsoft.web.security.RequiresComposerAccess)) && execution(* *(..))")
   public Object authorize(ProceedingJoinPoint joinPoint) throws Throwable {
      if(!securityEngine.isSecurityEnabled()) {
         return joinPoint.proceed();
      }

      String refusal = Catalog.getCatalog().getString(
         "composer.dashboard.authorization.permissionDenied");
      boolean permitted = false;

      try {
         permitted = isPermitted(joinPoint.getArgs());
      }
      catch(SecurityException ex) {
         LOG.debug("Failed to check composer access", ex);
         refusal = ex.getMessage();
      }

      if(!permitted) {
         Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
         boolean message = AnnotatedElementUtils.hasAnnotation(method, MessageMapping.class);
         throw message ? new AlwaysShownMessageException(refusal) :
            new java.lang.SecurityException(refusal);
      }

      return joinPoint.proceed();
   }

   // For a shared dashboard of the host organization, the permission check uses the user's own
   // organization whether or not the current organization was switched, as opening it does.
   private boolean isPermitted(Object[] args) throws SecurityException {
      return securityEngine.checkPermission(
         getUser(args), ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS);
   }

   private static Principal getUser(Object[] args) {
      return Arrays.stream(args)
         .filter(Principal.class::isInstance)
         .map(Principal.class::cast)
         .findFirst()
         .orElseGet(ThreadContext::getContextPrincipal);
   }

   private final SecurityEngine securityEngine;
   private static final Logger LOG = LoggerFactory.getLogger(ComposerAccessAspect.class);
}
