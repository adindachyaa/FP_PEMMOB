package com.its.laporlens.models;

public class Report {
    private int id;
    private String reporterNrp;
    private String reporterName;
    private String title;
    private String category;
    private String urgency;
    private String description;
    private String status;
    private String followUpNote;
    private String photoPath;
    private double latitude;
    private double longitude;
    private double gpsAccuracy;
    private boolean isMockLocation;
    private String address;
    private double azimuth;
    private double pitch;
    private double roll;
    private double lightLux;
    private String lightCondition;
    private boolean isStable;
    private String aiConsistencyNote;
    private String weatherInfo;
    private boolean isSynced;
    private String createdAt;

    public Report() {}

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getReporterNrp() { return reporterNrp; }
    public void setReporterNrp(String reporterNrp) { this.reporterNrp = reporterNrp; }

    public String getReporterName() { return reporterName; }
    public void setReporterName(String reporterName) { this.reporterName = reporterName; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getUrgency() { return urgency; }
    public void setUrgency(String urgency) { this.urgency = urgency; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getFollowUpNote() { return followUpNote; }
    public void setFollowUpNote(String followUpNote) { this.followUpNote = followUpNote; }

    public String getPhotoPath() { return photoPath; }
    public void setPhotoPath(String photoPath) { this.photoPath = photoPath; }

    public double getLatitude() { return latitude; }
    public void setLatitude(double latitude) { this.latitude = latitude; }

    public double getLongitude() { return longitude; }
    public void setLongitude(double longitude) { this.longitude = longitude; }

    public double getGpsAccuracy() { return gpsAccuracy; }
    public void setGpsAccuracy(double gpsAccuracy) { this.gpsAccuracy = gpsAccuracy; }

    public boolean isMockLocation() { return isMockLocation; }
    public void setMockLocation(boolean mockLocation) { isMockLocation = mockLocation; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public double getAzimuth() { return azimuth; }
    public void setAzimuth(double azimuth) { this.azimuth = azimuth; }

    public double getPitch() { return pitch; }
    public void setPitch(double pitch) { this.pitch = pitch; }

    public double getRoll() { return roll; }
    public void setRoll(double roll) { this.roll = roll; }

    public double getLightLux() { return lightLux; }
    public void setLightLux(double lightLux) { this.lightLux = lightLux; }

    public String getLightCondition() { return lightCondition; }
    public void setLightCondition(String lightCondition) { this.lightCondition = lightCondition; }

    public boolean isStable() { return isStable; }
    public void setStable(boolean stable) { isStable = stable; }

    public String getAiConsistencyNote() { return aiConsistencyNote; }
    public void setAiConsistencyNote(String aiConsistencyNote) { this.aiConsistencyNote = aiConsistencyNote; }

    public String getWeatherInfo() { return weatherInfo; }
    public void setWeatherInfo(String weatherInfo) { this.weatherInfo = weatherInfo; }

    public boolean isSynced() { return isSynced; }
    public void setSynced(boolean synced) { isSynced = synced; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
}
