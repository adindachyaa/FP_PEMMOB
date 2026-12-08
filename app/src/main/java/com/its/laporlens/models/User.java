package com.its.laporlens.models;

public class User {
    private int id;
    private String nrp;
    private String nama;
    private String departemen;
    private String passwordHash;

    public User(int id, String nrp, String nama, String departemen, String passwordHash) {
        this.id = id;
        this.nrp = nrp;
        this.nama = nama;
        this.departemen = departemen;
        this.passwordHash = passwordHash;
    }

    public int getId() { return id; }
    public String getNrp() { return nrp; }
    public String getNama() { return nama; }
    public String getDepartemen() { return departemen; }
    public String getPasswordHash() { return passwordHash; }
}