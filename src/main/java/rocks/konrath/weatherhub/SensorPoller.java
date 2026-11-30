package rocks.konrath.weatherhub;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.faulttolerance.exceptions.FaultToleranceException;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

import tools.jackson.databind.ObjectMapper;

import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.scheduler.Scheduled;

/**
 * Reads all sensors of the configured phone id every {@code weatherhub.poll-interval} and publishes them:
 * <ol>
 * <li>{@value Topics#ONLINE} to the availability topic (again on every poll, so it is restored after a reconnect),</li>
 * <li>the Home Assistant discovery message of a sensor when it is new or its entities changed,</li>
 * <li>the current values of every sensor to its state topic.</li>
 * </ol>
 * When Home Assistant (re)starts and publishes {@value Topics#ONLINE} to {@code <discovery prefix>/status}, the
 * discovery messages and the last states are published again. On shutdown, {@value Topics#OFFLINE} is published;
 * if the application dies, the broker publishes it as last will.
 * <p>
 * Metrics: {@code weatherhub_polls_total{result=success|error}}, {@code weatherhub_poll_sensors} and
 * {@code weatherhub_poll_last_success_seconds} (epoch seconds of the last successful poll).
 */
@ApplicationScoped
public class SensorPoller {

	private static final Logger LOG = Logger.getLogger(SensorPoller.class);

	private static final Pattern PHONE_ID = Pattern.compile("[A-Za-z0-9]+");

	public static final String HOME_ASSISTANT_STATUS_CHANNEL = "homeassistant-status";

	@Inject
	SensorService sensorService;

	@Inject
	MqttPublisher publisher;

	@Inject
	MqttConfig config;

	@Inject
	Topics topics;

	@Inject
	ObjectMapper objectMapper;

	@Inject
	MeterRegistry registry;

	@ConfigProperty(name = "weatherhub.phone-id")
	String phoneId;

	@ConfigProperty(name = "weatherhub.zone", defaultValue = "Europe/Berlin")
	String zone;

	@ConfigProperty(name = "quarkus.application.version", defaultValue = "unknown")
	String version;

	Clock clock = Clock.systemUTC();

	/** Discovery message last published per sensor id, to publish it only when it changes. */
	private final Map<String, String> publishedDiscovery = new ConcurrentHashMap<>();
	/** Discovery message and state last published per sensor id, to repeat them when Home Assistant restarts. */
	private final Map<String, String> lastDiscovery = new ConcurrentHashMap<>();
	private final Map<String, String> lastState = new ConcurrentHashMap<>();

	private final AtomicLong lastSuccessEpochSeconds = new AtomicLong();
	private final AtomicLong sensorCount = new AtomicLong();
	private final AtomicReference<Instant> lastSuccess = new AtomicReference<>();
	private final AtomicReference<String> lastError = new AtomicReference<>();

	@PostConstruct
	void init() {
		if (phoneId == null || !PHONE_ID.matcher(phoneId.trim()).matches()) {
			throw new IllegalStateException("WEATHERHUB_PHONE_ID must be alphanumeric, but is '" + phoneId + "'");
		}
		phoneId = phoneId.trim();
		registry.gauge("weatherhub.poll.last.success.seconds", lastSuccessEpochSeconds);
		registry.gauge("weatherhub.poll.sensors", sensorCount);
	}

	@Scheduled(identity = "poll", every = "${weatherhub.poll-interval}", delayed = "${weatherhub.initial-delay}",
			concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
	void scheduledPoll() {
		poll();
	}

	/** Reads all sensors and publishes them; returns {@code false} if the sensors could not be read. */
	public boolean poll() {
		Set<Sensor> sensors;
		try {
			SensorService.Result<Set<Sensor>> result = sensorService.loadSensors(phoneId);
			sensors = result.value();
			if (result.stale()) {
				LOG.warnf("Mobile Alerts unavailable, publishing values of %s", result.fetchedAt());
			}
		} catch (WeatherhubException | FaultToleranceException e) {
			LOG.errorf("Could not read the sensors of phone id %s: %s", phoneId, e.getMessage());
			lastError.set(e.getMessage());
			registry.counter("weatherhub.polls", "result", "error").increment();
			return false;
		}

		publisher.publish(MqttPublisher.TYPE_AVAILABILITY, topics.availability(), Topics.ONLINE, true);
		ZoneId zoneId = ZoneId.of(zone);
		for (Sensor sensor : sensors) {
			String id = sensor.getId();
			if (config.discovery().enabled()) {
				String discovery = json(SensorPayloads.discovery(sensor, topics, version, config.qos()));
				lastDiscovery.put(id, discovery);
				if (!discovery.equals(publishedDiscovery.get(id))) {
					LOG.infof("Publishing Home Assistant discovery of sensor %s (%s)", id, sensor.getLabel());
					publisher.publish(MqttPublisher.TYPE_DISCOVERY, topics.discovery(id), discovery, true);
					publishedDiscovery.put(id, discovery);
				}
			}
			String state = json(SensorPayloads.state(sensor, zoneId));
			lastState.put(id, state);
			publisher.publish(MqttPublisher.TYPE_STATE, topics.state(id), state, config.retain());
		}

		Instant now = clock.instant();
		lastSuccess.set(now);
		lastError.set(null);
		lastSuccessEpochSeconds.set(now.getEpochSecond());
		sensorCount.set(sensors.size());
		registry.counter("weatherhub.polls", "result", "success").increment();
		LOG.debugf("Published %d sensors of phone id %s", sensors.size(), phoneId);
		return true;
	}

	/**
	 * Birth message of Home Assistant: after a restart it has to receive the discovery messages again, and the
	 * states afterwards.
	 */
	@Incoming(HOME_ASSISTANT_STATUS_CHANNEL)
	void onHomeAssistantStatus(String status) {
		if (!config.discovery().enabled() || !Topics.ONLINE.equalsIgnoreCase(status.trim())) {
			return;
		}
		LOG.infof("Home Assistant is online, publishing discovery of %d sensors again", lastDiscovery.size());
		publisher.publish(MqttPublisher.TYPE_AVAILABILITY, topics.availability(), Topics.ONLINE, true);
		lastDiscovery.forEach((id, discovery) -> publisher.publish(MqttPublisher.TYPE_DISCOVERY, topics.discovery(id),
				discovery, true));
		lastState.forEach((id, state) -> publisher.publish(MqttPublisher.TYPE_STATE, topics.state(id), state,
				config.retain()));
	}

	/** Marks all sensors as unavailable before the connection is closed. */
	void onShutdown(@Observes @Priority(1) ShutdownEvent event) {
		publisher.publishAndWait(MqttPublisher.TYPE_AVAILABILITY, topics.availability(), Topics.OFFLINE, true,
				Duration.ofSeconds(3));
	}

	/** Publishes all discovery messages again on the next poll. */
	void forgetPublishedDiscovery() {
		publishedDiscovery.clear();
	}

	/** Time of the last successful poll; {@code null} before the first one. */
	public Instant lastSuccess() {
		return lastSuccess.get();
	}

	/** Error of the last poll; {@code null} if it succeeded. */
	public String lastError() {
		return lastError.get();
	}

	public long sensorCount() {
		return sensorCount.get();
	}

	private String json(Object value) {
		return objectMapper.writeValueAsString(value);
	}
}
