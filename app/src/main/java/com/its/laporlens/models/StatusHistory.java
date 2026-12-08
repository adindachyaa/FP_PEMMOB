package com.its.laporlens.models;

/** Satu entri riwayat perubahan status sebuah laporan. */
public class StatusHistory {
    private int id;
    private int reportId;
    private String status;
    private String note;
    private String changedBy;
    private String changedAt;

    public StatusHistory() {}

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public int getReportId() { return reportId; }
    public void setReportId(int reportId) { this.reportId = reportId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }

    public String getChangedBy() { return changedBy; }
    public void setChangedBy(String changedBy) { this.changedBy = changedBy; }

    public String getChangedAt() { return changedAt; }
    public void setChangedAt(String changedAt) { this.changedAt = changedAt; }
}
