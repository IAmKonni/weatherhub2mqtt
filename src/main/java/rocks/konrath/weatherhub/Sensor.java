package rocks.konrath.weatherhub;

import java.time.LocalDateTime;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * Base type for all sensors read from the Mobile Alerts overview page.
 * <p>
 * {@code lowBattery} and {@code lastSeen} are only known for values from the REST API.
 */
@RegisterForReflection
public class Sensor {

	private String id;
	private String label;
	private LocalDateTime time;
	private Boolean lowBattery;
	private LocalDateTime lastSeen;
	private String source = SOURCE_PORTAL;

	/** Values read from the HTML portal. */
	public static final String SOURCE_PORTAL = "portal";
	/** Values read from the official REST API. */
	public static final String SOURCE_API = "api";

	public String getId() {
		return id;
	}

	public void setId(String id) {
		this.id = id;
	}

	public String getLabel() {
		return label;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	public LocalDateTime getTime() {
		return time;
	}

	public void setTime(LocalDateTime time) {
		this.time = time;
	}

	/** {@code true} if the sensor reports a low battery; {@code null} if unknown. */
	public Boolean getLowBattery() {
		return lowBattery;
	}

	public void setLowBattery(Boolean lowBattery) {
		this.lowBattery = lowBattery;
	}

	/** When the sensor last transmitted (also without new measurement); {@code null} if unknown. */
	public LocalDateTime getLastSeen() {
		return lastSeen;
	}

	public void setLastSeen(LocalDateTime lastSeen) {
		this.lastSeen = lastSeen;
	}

	/** Where the values come from: {@link #SOURCE_API} or {@link #SOURCE_PORTAL}. */
	public String getSource() {
		return source;
	}

	public void setSource(String source) {
		this.source = source;
	}

	@Override
	public String toString() {
		return getClass().getSimpleName() + " [id=" + id + ", label=" + label + ", time=" + time + "]";
	}
}
