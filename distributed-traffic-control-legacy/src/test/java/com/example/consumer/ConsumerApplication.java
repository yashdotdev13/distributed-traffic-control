
package com.example.consumer;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

@SpringBootApplication
@ComponentScan(
        basePackages = "com.example.consumer",
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {
                        ConsumerIntegrationTest.CustomExtensionBeans.class,
                        ConsumerIntegrationTest.CustomBootstrapBeans.class,
                        ConsumerIntegrationTest.CustomAlgorithmBeans.class,
                        ConsumerIntegrationTest.NoMatchingPolicyBeans.class,
                        ConsumerIntegrationTest.AvailableQuotaBeans.class
                }
        )
)
public class ConsumerApplication {
}

