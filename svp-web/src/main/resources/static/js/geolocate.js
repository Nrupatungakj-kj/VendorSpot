(function () {
    var btn = document.getElementById("detect-location-btn");
    var status = document.getElementById("geo-status");
    var latInput = document.getElementById("latitude");
    var lonInput = document.getElementById("longitude");
    if (!btn || !status || !latInput || !lonInput) return;

    var msgUnavailable = status.getAttribute("data-msg-unavailable")
        || "Location detection is unavailable. Please select your locality and landmark below.";
    var msgDetecting = status.getAttribute("data-msg-detecting")
        || "Detecting your location...";
    var msgDetected = status.getAttribute("data-msg-detected")
        || "Detected coordinates:";
    var msgDenied = status.getAttribute("data-msg-denied")
        || "Location permission denied or failed. Please pick your locality and landmark below.";

    btn.addEventListener("click", function () {
        if (!navigator.geolocation) {
            status.textContent = msgUnavailable;
            return;
        }
        status.textContent = msgDetecting;
        navigator.geolocation.getCurrentPosition(
            function (pos) {
                latInput.value = pos.coords.latitude.toFixed(6);
                lonInput.value = pos.coords.longitude.toFixed(6);
                status.textContent = msgDetected + " " + latInput.value + ", " + lonInput.value;
            },
            function () {
                status.textContent = msgDenied;
            },
            { enableHighAccuracy: true, timeout: 10000 }
        );
    });
})();
