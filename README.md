# weatherhub2mqtt

[![Maven and Docker build](https://github.com/IAmKonni/weatherhub2mqtt/actions/workflows/maven_and_docker.yml/badge.svg)](https://github.com/IAmKonni/weatherhub2mqtt/actions/workflows/maven_and_docker.yml)

weatherhub2mqtt reads all WeatherHub / Mobile Alerts sensors of a phone id at a fixed interval and publishes
their values to an MQTT broker, including the configuration for
[Home Assistant MQTT discovery](https://www.home-assistant.io/integrations/mqtt/#mqtt-discovery). It is a Quarkus
application, shipped as a native executable (no JVM) in a small Docker image.

It shares the sensor-reading code with [weatherhub-proxy](https://github.com/IAmKonni/weatherhub-proxy).

### Data sources

* The **list of sensors and their names** come from the web portal https://measurements.mobile-alerts.eu
  (the official API cannot list the sensors of a phone id). The portal is asked at most once per hour for it.
* The **current values** come from the [official Mobile Alerts REST API](https://mobile-alerts.eu/info/public_server_api_documentation.pdf)
  first. It also reports a low battery and when a sensor was last seen.
* For sensors the REST API delivers no values for (unsupported types, no measurement), and whenever the
  REST API is unavailable, the values of the portal are used.

Supported sensors:

* temperature (and humidity) sensors
* temperature/humidity sensors with three additional channels (ID11)
* rain sensors

## Quick start

```yaml
services:
  weatherhub2mqtt:
    image: iamkonni/weatherhub2mqtt:latest
    container_name: weatherhub2mqtt
    environment:
      - TZ=Europe/Berlin
      - WEATHERHUB_PHONE_ID=123456789012
      - WEATHERHUB_POLL_INTERVAL=5m
      - MQTT_HOST=mosquitto
      - MQTT_USERNAME=weatherhub
      - MQTT_PASSWORD=secret
    restart: unless-stopped
```

or

```shell
docker run -d --name weatherhub2mqtt --restart unless-stopped \
  -e WEATHERHUB_PHONE_ID=123456789012 -e MQTT_HOST=192.168.1.10 \
  iamkonni/weatherhub2mqtt:latest
```

The phone id is shown in the WeatherHub / Mobile Alerts app on your smartphone. Once the container is running,
every sensor appears in Home Assistant as a device under *Settings → Devices & services → MQTT*.

The image is a native executable for `linux/amd64` and `linux/arm64` (e.g. Raspberry Pi 4/5) and is published
to Docker Hub and the GitHub Container Registry:

* `iamkonni/weatherhub2mqtt`
* `ghcr.io/iamkonni/weatherhub2mqtt`

| Tag | Description |
|---|---|
| `latest` | Latest build of `master` |
| `1.0.0`, `1.0`, `1` | Releases; pin `1` to get all compatible updates |
| `<commit sha>` | Build of a specific commit of `master` |

## Configuration

All settings are environment variables.

### Sensors

| Variable | Default | Description |
|---|---|---|
| `WEATHERHUB_PHONE_ID` | – (required) | Phone id of the WeatherHub / Mobile Alerts app |
| `WEATHERHUB_POLL_INTERVAL` | `5m` | How often the sensors are read and published, e.g. `90s`, `5m`, `PT10M` |
| `WEATHERHUB_INITIAL_DELAY` | `5s` | Delay of the first poll after the start |
| `WEATHERHUB_ZONE` | `Europe/Berlin` | Time zone of the portal; timestamps are published with its offset |
| `WEATHERHUB_API_ENABLED` | `true` | Use the official REST API for current values; `false` uses the portal only |
| `WEATHERHUB_API_URL` | `https://www.data199.com/api/pv1/device/lastmeasurement` | URL of the official REST API |
| `WEATHERHUB_BASE_URL` | `https://measurements.mobile-alerts.eu/` | URL of the Mobile Alerts web portal |
| `WEATHERHUB_TIMEOUT` | `PT15S` | Timeout for requests to the portal and the REST API (ISO-8601 duration) |
| `WEATHERHUB_DIRECTORY_TTL` | `PT1H` | How often the list of sensors and their names is read from the portal |
| `WEATHERHUB_CACHE_STALE_MAX_AGE` | `PT1H` | Maximum age of portal values that are published again while the portal is unavailable |

The sensors transmit about every 7 minutes, so intervals below one minute bring no benefit. The REST API allows
at most 3 calls per sensor and minute.

### MQTT

| Variable | Default | Description |
|---|---|---|
| `MQTT_HOST` | `localhost` | Host name or IP address of the broker |
| `MQTT_PORT` | `1883` | Port of the broker |
| `MQTT_USERNAME` | – | User name, if the broker requires authentication |
| `MQTT_PASSWORD` | – | Password |
| `MQTT_CLIENT_ID` | `weatherhub2mqtt` | Client id; must be unique per broker (change it when running several instances) |
| `MQTT_SSL` | `false` | Connect via TLS (usually port 8883) |
| `MQTT_TRUST_ALL` | `false` | Accept any server certificate, e.g. self-signed ones |
| `MQTT_BASE_TOPIC` | `weatherhub2mqtt` | Prefix of the state and availability topics |
| `MQTT_QOS` | `1` | QoS of all published messages |
| `MQTT_RETAIN` | `true` | Publish the states as retained messages |
| `MQTT_DISCOVERY_ENABLED` | `true` | Publish Home Assistant discovery messages |
| `MQTT_DISCOVERY_PREFIX` | `homeassistant` | Discovery prefix configured in Home Assistant |

### Other

| Variable | Default | Description |
|---|---|---|
| `QUARKUS_HTTP_PORT` | `8080` | Port of the health and metrics endpoints |
| `WEATHERHUB_HEALTH_MAX_FAILED_POLLS` | `3` | Readiness is `DOWN` if no poll succeeded for this many intervals |
| `WEATHERHUB_HEALTHCHECK_PATH` | `/q/health` | Endpoint asked by the Docker health check, e.g. `/q/health/live` |
| `QUARKUS_LOG_CATEGORY__ROCKS_KONRATH__LEVEL` | `INFO` | `DEBUG` logs every published message |

## MQTT topics

| Topic | Retained | Payload |
|---|---|---|
| `weatherhub2mqtt/status` | yes | `online` / `offline` |
| `weatherhub2mqtt/<sensor id>` | yes (`MQTT_RETAIN`) | Current values as JSON |
| `homeassistant/device/weatherhub_<sensor id>/config` | yes | Home Assistant device discovery |

`online` is published on every poll. On shutdown the application publishes `offline`; if it dies or loses the
connection, the broker publishes `offline` as last will, so Home Assistant shows the sensors as unavailable.

State of a temperature/humidity sensor:

```json
{
  "label": "Außen",
  "temperature": 6.5,
  "humidity": 87,
  "battery_low": "OFF",
  "time": "2022-09-23T09:24:26+02:00",
  "last_seen": "2022-09-23T09:24:29+02:00",
  "source": "api"
}
```

| Key | Sensors | Description |
|---|---|---|
| `label` | all | Name of the sensor as set in the Mobile Alerts app (`null` if none) |
| `temperature`, `humidity` | temperature (humidity) sensors | °C, % |
| `temperature_1` … `temperature_3`, `humidity_1` … `humidity_3` | ID11 | Additional channels 1–3 |
| `rain` | rain sensors | Rain of a recent period as shown by the portal (mm) |
| `rain_total` | rain sensors | Accumulated rain since the last reset (mm, REST API only) |
| `battery_low` | all | `ON` if the battery is low (REST API only) |
| `time` | all | Time of the measurement |
| `last_seen` | all | Last transmission, also without new measurement (REST API only) |
| `source` | all | `api` (official REST API) or `portal` |

Values that are not known (e.g. shown as `---` in the portal, or only delivered by the REST API) are `null`;
Home Assistant shows them as *unknown*.

## Home Assistant

weatherhub2mqtt uses the [device discovery](https://www.home-assistant.io/integrations/mqtt/#device-discovery-payload)
(Home Assistant 2024.11 or later): one device per sensor, named after the sensor in the app, with these entities:

| Entity | Type | Sensors |
|---|---|---|
| Temperature, Humidity | `sensor` (`temperature`, `humidity`) | temperature (humidity) sensors |
| Temperature 1–3, Humidity 1–3 | `sensor` | ID11 |
| Rain, Rain total | `sensor` (`precipitation`) | rain sensors |
| Battery | `binary_sensor` (`battery`, diagnostic) | all |
| Last measurement | `sensor` (`timestamp`, diagnostic) | all |
| Last seen | `sensor` (`timestamp`, diagnostic, disabled by default) | all |

The discovery messages are retained and published again when Home Assistant restarts (birth message `online`
on `homeassistant/status`). To remove a sensor from Home Assistant, delete the device there and clear the
retained message, e.g. `mosquitto_pub -r -n -t homeassistant/device/weatherhub_<sensor id>/config`.

## Health check and metrics

Endpoints: `/q/health`, `/q/health/live`, `/q/health/ready`, `/q/metrics` (port 8080; not needed for operation,
so it does not have to be published).

`/q/health` contains the state of the MQTT connection and the check `weatherhub poll`, which turns `DOWN` if no
poll succeeded for `WEATHERHUB_HEALTH_MAX_FAILED_POLLS` intervals (e.g. Mobile Alerts unreachable).

The image contains a Docker `HEALTHCHECK` (every 30 seconds, unhealthy after 3 failed checks). Since the image
has no shell and no curl/wget, the application binary checks itself: `/application --healthcheck` asks
`/q/health` of the running instance and exits with `0` (HTTP 200) or `1`. To keep the container healthy while
Mobile Alerts is unreachable, set `WEATHERHUB_HEALTHCHECK_PATH=/q/health/live`.

Besides the standard Quarkus metrics, `/q/metrics` (Prometheus format) contains:

| Metric | Description |
|---|---|
| `weatherhub_polls_total{result}` | Polls by result (`success`, `error`) |
| `weatherhub_poll_last_success_seconds` | Time of the last successful poll (epoch seconds) |
| `weatherhub_poll_sensors` | Number of sensors of the last successful poll |
| `weatherhub_mqtt_messages_total{type,result}` | Published messages (`type`: `availability`, `discovery`, `state`; `result`: `sent`, `failed`) |
| `weatherhub_upstream_requests_seconds{page,outcome}` | Duration and count of requests to the portal (`overview`) and the REST API (`api`) |
| `weatherhub_upstream_last_success_seconds` | Time of the last successful portal request (epoch seconds) |
| `weatherhub_sensor_values_total{source}` | Sensor values by source (`api`, `portal`) |
| `weatherhub_parser_skipped_tiles_total` | Sensor tiles that could not be parsed; a rising value usually means the portal changed its HTML |

## Building

Requirements: Java 25 and Docker. Maven is provided via the wrapper.

```shell
# run tests and build the JVM application
./mvnw verify

# build the native executable inside a container (no local GraalVM needed)
./mvnw package -Dnative -Dquarkus.native.container-build=true
docker build -f src/main/docker/Dockerfile.native-distroless -t weatherhub2mqtt .
```

The tests use an in-memory MQTT connector, so no broker is needed.

The GitHub Action runs the tests and builds the native image for amd64 and arm64 on every push and pull request.
On pushes to `master` and on release tags it publishes the multi-arch image to Docker Hub (repository secrets
`DOCKER_USER` and `DOCKER_PASSWORD`, a Docker Hub access token with the scope "Read, Write, Delete") and to GHCR
(no secret needed). On pushes to `master` it also publishes this README as the description of the Docker Hub
repository. Dependabot opens weekly pull requests for Maven dependencies, GitHub Actions and base images.

### Releasing

1. Set the version in `pom.xml` (e.g. `1.0.0`) and merge it into `master`.
2. Tag the commit (`v1.0.0` or `1.0.0`) and push the tag:

   ```shell
   git tag v1.0.0
   git push origin v1.0.0
   ```

The workflow checks that the tag matches the version in `pom.xml`, publishes the image as `1.0.0`, `1.0` and `1`
and creates a GitHub release with generated release notes.

## License

Licensed under the [Apache License, Version 2.0](LICENSE).
