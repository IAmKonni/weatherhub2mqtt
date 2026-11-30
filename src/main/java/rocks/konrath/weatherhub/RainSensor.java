package rocks.konrath.weatherhub;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * Rainfall sensor. {@code rainfall} is the value shown by the portal for a recent period (mm);
 * {@code rainTotal} is the accumulated rain since the last reset from the REST API (mm).
 * Both are {@code null} if unknown.
 */
@RegisterForReflection
public class RainSensor extends Sensor {

	private Float rainfall;
	private Float rainTotal;

	public Float getRainfall() {
		return rainfall;
	}

	public void setRainfall(Float rainfall) {
		this.rainfall = rainfall;
	}

	public Float getRainTotal() {
		return rainTotal;
	}

	public void setRainTotal(Float rainTotal) {
		this.rainTotal = rainTotal;
	}

	@Override
	public String toString() {
		return getClass().getSimpleName() + " [id=" + getId() + ", label=" + getLabel() + ", time=" + getTime()
				+ ", rainfall=" + rainfall + ", rainTotal=" + rainTotal + "]";
	}
}
