package rocks.konrath.weatherhub;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

/**
 * Readiness: {@code DOWN} if no poll succeeded for {@code weatherhub.health.max-failed-polls} poll intervals
 * (e.g. Mobile Alerts unreachable for a longer time). Until then, temporary failures are tolerated.
 */
@Readiness
@ApplicationScoped
public class PollHealthCheck implements HealthCheck {

	@Inject
	SensorPoller poller;

	@ConfigProperty(name = "weatherhub.poll-interval")
	Duration pollInterval;

	@ConfigProperty(name = "weatherhub.initial-delay")
	Duration initialDelay;

	@ConfigProperty(name = "weatherhub.health.max-failed-polls", defaultValue = "3")
	int maxFailedPolls;

	Clock clock = Clock.systemUTC();

	private final Instant started = Instant.now();

	@Override
	public HealthCheckResponse call() {
		Instant now = clock.instant();
		Instant lastSuccess = poller.lastSuccess();
		Instant reference = lastSuccess != null ? lastSuccess : started.plus(initialDelay);
		boolean up = !now.isAfter(reference.plus(pollInterval.multipliedBy(maxFailedPolls)));

		HealthCheckResponseBuilder response = HealthCheckResponse.named("weatherhub poll").status(up)
				.withData("sensors", poller.sensorCount());
		if (lastSuccess != null) {
			response.withData("lastSuccess", lastSuccess.toString());
		}
		if (poller.lastError() != null) {
			response.withData("lastError", poller.lastError());
		}
		return response.build();
	}
}
