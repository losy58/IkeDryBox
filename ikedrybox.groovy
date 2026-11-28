/**
 *  IkeDryBox (helyi HTTP)
 *
 *  A doboz /api/status cimet kerdezi le. Csak olvas: a szaritast nem inditja es nem allitja le.
 *  A 0 C / 0 % ertekparost ervenytelen meresnek veszi, es nem kuldi tovabb.
 */
metadata {
    definition(name: "IkeDryBox", namespace: "losy58", author: "losy58") {
        capability "Initialize"
        capability "Refresh"
        capability "Sensor"
        capability "TemperatureMeasurement"
        capability "RelativeHumidityMeasurement"
        capability "ContactSensor"          // open = szaritas folyamatban

        attribute "dryerState", "string"    // ready, drying, done
        attribute "timeRemaining", "string"
        attribute "targetTemperature", "number"
        attribute "filament", "string"
        attribute "heater", "number"
        attribute "fan", "number"
        attribute "sensorStatus", "string"  // ok, no data
        attribute "healthStatus", "string"  // online, offline
    }
    preferences {
        input name: "ip", type: "text", title: "A doboz IP cime", defaultValue: "192.168.0.86", required: true
        input name: "pollSeconds", type: "enum", title: "Lekerdezes gyakorisaga", options: ["30": "30 mp", "60": "1 perc", "300": "5 perc"], defaultValue: "60"
        input name: "logEnable", type: "bool", title: "Reszletes naplozas", defaultValue: false
    }
}

void installed() { initialize() }

void updated() { initialize() }

void initialize() {
    unschedule()
    state.failures = 0
    refresh()
}

void refresh() {
    runIn((settings.pollSeconds ?: "60") as Integer, "refresh")
    String host = (settings.ip ?: "192.168.0.86").trim()
    asynchttpGet("handleStatus", [uri: "http://${host}/api/status", contentType: "application/json", timeout: 8])
}

void handleStatus(response, data) {
    Map s = null
    try {
        if (!response.hasError() && response.status == 200) s = response.json
    } catch (e) {
        if (logEnable) log.debug "Ertelmezhetetlen valasz: ${e.message}"
    }
    if (s == null) {
        state.failures = (state.failures ?: 0) + 1
        // egyetlen kimaradt lekerdezes meg nem jelent offline allapotot
        if (state.failures >= 3) emit("healthStatus", "offline")
        return
    }
    state.failures = 0
    emit("healthStatus", "online")
    if (logEnable) log.debug "status: ${s}"

    BigDecimal t = (s.temp ?: 0) as BigDecimal
    BigDecimal h = (s.hum ?: 0) as BigDecimal
    if (t == 0 && h == 0) {
        emit("sensorStatus", "no data")
    } else {
        emit("sensorStatus", "ok")
        BigDecimal shown = (location.temperatureScale == "F") ? celsiusToFahrenheit(t) : t
        emit("temperature", shown.setScale(1, BigDecimal.ROUND_HALF_UP), "°${location.temperatureScale}")
        emit("humidity", h.setScale(0, BigDecimal.ROUND_HALF_UP), "%")
    }

    boolean running = s.running == true
    String dryer = running ? "drying" : (s.time_str == "0:00:00" ? "done" : "ready")
    emit("dryerState", dryer)
    emit("contact", running ? "open" : "closed")
    if (s.time_str != null) emit("timeRemaining", s.time_str.toString())
    if (s.target != null) emit("targetTemperature", s.target, "°C")
    if (s.filament != null) emit("filament", s.filament.toString())
    if (s.heater != null) emit("heater", s.heater)
    if (s.fan != null) emit("fan", s.fan)
}

private void emit(String name, value, String unit = null) {
    if (device.currentValue(name)?.toString() == value.toString()) return
    Map evt = [name: name, value: value, descriptionText: "${device.displayName} ${name}: ${value}${unit ? ' ' + unit : ''}"]
    if (unit) evt.unit = unit
    sendEvent(evt)
    if (name in ["dryerState", "healthStatus", "sensorStatus"]) log.info evt.descriptionText
}
