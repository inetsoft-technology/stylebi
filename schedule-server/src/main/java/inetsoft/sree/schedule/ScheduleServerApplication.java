/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.sree.schedule;

import inetsoft.sree.UserEnv;
import inetsoft.sree.internal.SingleNodeRmi;
import inetsoft.util.*;
import inetsoft.util.config.InetsoftConfig;
import inetsoft.util.log.LogManager;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import org.apache.commons.lang3.SystemUtils;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.nio.file.Paths;
import java.util.*;

/**
 * Spring Boot entry point for the standalone community schedule server process.
 * <p>
 * This class replaces the legacy {@code ScheduleServer.main()} startup path.
 * Pre-Spring configuration (system properties, logging, headless mode) is performed
 * here before the application context is started. RMI binding and scheduler startup
 * are handled by {@link ScheduleServerContext}.
 */
@SpringBootApplication
@ComponentScan(
   basePackages = {
      "inetsoft.sree.schedule",
      "inetsoft.util",
      "inetsoft.sree",
      "inetsoft.storage",
      "inetsoft.uql.asset.sync",
      "inetsoft.web.factory",
      "inetsoft.web.viewsheet.service",
      "inetsoft.web.viewsheet.model",
      "inetsoft.web.binding.service",
      "inetsoft.web.binding.drm",
      "inetsoft.web.binding.model"
   },
   excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class),
      @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = RuntimeViewsheetRef.class)
   }
)
@Import({ ScheduleServerContext.class, VSLayoutService.class })
public class ScheduleServerApplication {
   public static void main(String[] args) {
      ApplicationArguments appArguments = new DefaultApplicationArguments(args);
      System.setProperty("ScheduleServer", "true");

      // During process-aot, disable AOT runtime mode so the context can be analyzed
      if("true".equals(System.getProperty("spring.aot.processing"))) {
         System.setProperty("spring.aot.enabled", "false");
      }
      else {
         String home = null;

         if(appArguments.containsOption("sree.home")) {
            home = appArguments.getOptionValues("sree.home").getFirst();
         }

         if(home == null) {
            home = System.getProperty("sree.home");
         }

         if(home == null) {
            // environment is not available yet, we need to parse the config file directly
            YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
            factory.setResources(new ClassPathResource("application.yaml"));
            factory.afterPropertiesSet();
            Properties properties = factory.getObject();

            if(properties != null) {
               home = properties.getProperty("sree.home");
            }
         }

         if(home != null) {
            File homeFile = new File(home);
            homeFile.mkdirs();
            System.setProperty(
               "derby.stream.error.file",
               new File(homeFile, "derby.log").getAbsolutePath());
            ConfigurationContext.getContext().setHome(homeFile.getAbsolutePath());
            InetsoftConfig.BOOTSTRAP_INSTANCE =
               InetsoftConfig.load(Paths.get(homeFile.getAbsolutePath(), "inetsoft.yaml"));
         }

         System.setProperty("java.rmi.server.hostname",
                            SingleNodeRmi.host(Tool.getRmiIP(true)));
         LogManager.initializeForStartup();

         RuntimeMXBean runtimeBean = ManagementFactory.getRuntimeMXBean();
         List<String> arguments = runtimeBean.getInputArguments();

         for(int i = 0; i < arguments.size() - 1; i++) {
            if("-jar".equals(arguments.get(i))) {
               String jar = arguments.get(i + 1);

               if(jar.matches("^bootstrap.*\\.jar$")) {
                  FileSystemService.getInstance().getFile(jar).deleteOnExit();
               }

               break;
            }
         }

         if(SystemUtils.IS_OS_UNIX) {
            String val = System.getProperty("java.awt.headless");

            if(val == null || val.isEmpty()) {
               System.setProperty("java.awt.headless", "true");
            }
         }

         Catalog.setCatalogGetter(UserEnv.getCatalogGetter());
      }

      SpringApplication app = new SpringApplication(ScheduleServerApplication.class);
      app.setWebApplicationType(WebApplicationType.NONE);
      app.setLazyInitialization(true);
      // The scheduler is a non-web process; it doesn't register the server's custom health
      // contributors (OutOfMemory, Deadlock, etc.), so the server's health group configuration
      // (inherited via classpath application.yaml) would fail validation.
      app.setDefaultProperties(Map.of("management.endpoint.health.validate-group-membership", "false"));
      app.run(args);
   }
}
