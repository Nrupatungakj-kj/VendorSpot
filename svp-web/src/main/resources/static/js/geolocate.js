(function () {
    var btn = document.getElementById("detect-location-btn");
    var status = document.getElementById("geo-status");
    var latInput = document.getElementById("latitude");
    var lonInput = document.getElementById("longitude");
    if (!btn || !status || !latInput || !lonInput) return;
    btn.addEventListener("click", function () {
        if (!navigator.geolocation) {
            status.textContent = "Location detection is unavailable. Please select your area and landmark below.";
            return;
        }
        status.textContent = "Detecting your location...";
        navigator.geolocation.getCurrentPosition(
            function (pos) {
                latInput.value = pos.coords.latitude.toFixed(6);
                lonInput.value = pos.coords.longitude.toFixed(6);
                status.textContent = "Detected coordinates: " + latInput.value + ", " + lonInput.value;
            },
            function () {
                status.textContent = "Location permission denied or failed. Please pick your area and landmark below.";
            },
            { enableHighAccuracy: true, timeout: 10000 }
        );
    });
})();
