package com.its.laporlens.adapters;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.its.laporlens.R;
import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.SensorSnapshotHelper;
import com.its.laporlens.utils.ImageUtils;

import java.util.List;
import java.util.Locale;

public class ReportAdapter extends ArrayAdapter<Report> {

    private final int resource;
    private final LayoutInflater inflater;

    public ReportAdapter(@NonNull Context context, int resource, @NonNull List<Report> objects) {
        super(context, resource, objects);
        this.resource = resource;
        this.inflater = LayoutInflater.from(context);
    }

    private static class ViewHolder {
        View viewStatusAccent;
        ImageView imgThumb;
        TextView txtStatus;
        TextView txtUrgency;
        TextView txtCloudBadge;
        TextView txtTime;
        TextView txtTitle;
        TextView txtCategory;
        TextView txtLocation;
        TextView txtPillCompass;
        TextView txtPillLux;
        ImageView imgPillGps;
        TextView txtPillGps;
    }

    @NonNull
    @Override
    public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(resource, parent, false);
            holder = new ViewHolder();
            holder.viewStatusAccent = convertView.findViewById(R.id.viewStatusAccent);
            holder.imgThumb = convertView.findViewById(R.id.imgThumb);
            holder.txtStatus = convertView.findViewById(R.id.txtStatus);
            holder.txtUrgency = convertView.findViewById(R.id.txtUrgency);
            holder.txtCloudBadge = convertView.findViewById(R.id.txtCloudBadge);
            holder.txtTime = convertView.findViewById(R.id.txtTime);
            holder.txtTitle = convertView.findViewById(R.id.txtTitle);
            holder.txtCategory = convertView.findViewById(R.id.txtCategory);
            holder.txtLocation = convertView.findViewById(R.id.txtLocation);
            holder.txtPillCompass = convertView.findViewById(R.id.txtPillCompass);
            holder.txtPillLux = convertView.findViewById(R.id.txtPillLux);
            holder.imgPillGps = convertView.findViewById(R.id.imgPillGps);
            holder.txtPillGps = convertView.findViewById(R.id.txtPillGps);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        Report report = getItem(position);
        if (report != null) {
            Context ctx = getContext();
            holder.txtTitle.setText(report.getTitle());
            holder.txtCategory.setText(report.getCategory());
            holder.txtTime.setText(formatShortTime(report.getCreatedAt()));

            // Status Badge + Vertical Accent Strip
            String status = report.getStatus() != null ? report.getStatus() : "Menunggu";
            holder.txtStatus.setText(status);
            if ("Selesai".equalsIgnoreCase(status)) {
                applyBadgeStyle(ctx, holder.txtStatus, R.color.success, R.color.success_bg);
                holder.viewStatusAccent.setBackgroundColor(ContextCompat.getColor(ctx, R.color.success));
            } else if ("Diproses".equalsIgnoreCase(status)) {
                applyBadgeStyle(ctx, holder.txtStatus, R.color.warning, R.color.warning_bg);
                holder.viewStatusAccent.setBackgroundColor(ContextCompat.getColor(ctx, R.color.warning));
            } else {
                applyBadgeStyle(ctx, holder.txtStatus, R.color.danger, R.color.danger_bg);
                holder.viewStatusAccent.setBackgroundColor(ContextCompat.getColor(ctx, R.color.danger));
            }

            // Urgency Badge
            String urgency = report.getUrgency() != null ? report.getUrgency() : "Sedang";
            holder.txtUrgency.setText(urgency);
            if ("Darurat".equalsIgnoreCase(urgency)) {
                applyBadgeStyle(ctx, holder.txtUrgency, R.color.danger, R.color.danger_bg);
            } else if ("Sedang".equalsIgnoreCase(urgency)) {
                applyBadgeStyle(ctx, holder.txtUrgency, R.color.warning, R.color.warning_bg);
            } else {
                applyBadgeStyle(ctx, holder.txtUrgency, R.color.primary, R.color.primary_soft);
            }

            // Cloud Sync Badge
            if (report.isSynced()) {
                holder.txtCloudBadge.setVisibility(View.VISIBLE);
                applyBadgeStyle(ctx, holder.txtCloudBadge, R.color.teal, R.color.teal_soft);
            } else {
                holder.txtCloudBadge.setVisibility(View.GONE);
            }

            // Address / Location
            String addr = report.getAddress();
            if (addr != null && !addr.trim().isEmpty()) {
                holder.txtLocation.setText(addr);
            } else if (report.getLatitude() != 0 || report.getLongitude() != 0) {
                holder.txtLocation.setText(String.format(Locale.US, "%.5f, %.5f", report.getLatitude(), report.getLongitude()));
            } else {
                holder.txtLocation.setText("Area Kampus ITS Surabaya");
            }

            // 3 Sensor Pills
            String compassShort = SensorSnapshotHelper.getCompassShort(report.getAzimuth());
            holder.txtPillCompass.setText(String.format(Locale.US, "%.0f° %s", report.getAzimuth(), compassShort));
            holder.txtPillLux.setText(String.format(Locale.US, "%.0f Lux", report.getLightLux()));

            if (report.isMockLocation()) {
                holder.txtPillGps.setText("MOCK GPS");
                holder.txtPillGps.setTextColor(ContextCompat.getColor(ctx, R.color.danger));
                holder.imgPillGps.setColorFilter(ContextCompat.getColor(ctx, R.color.danger));
            } else if (report.getLatitude() != 0 || report.getLongitude() != 0) {
                holder.txtPillGps.setText(String.format(Locale.US, "±%.0fm Asli", Math.max(1.0, report.getGpsAccuracy())));
                holder.txtPillGps.setTextColor(ContextCompat.getColor(ctx, R.color.textPrimary));
                holder.imgPillGps.setColorFilter(ContextCompat.getColor(ctx, R.color.success));
            } else {
                holder.txtPillGps.setText("GPS -");
                holder.txtPillGps.setTextColor(ContextCompat.getColor(ctx, R.color.textSecondary));
                holder.imgPillGps.setColorFilter(ContextCompat.getColor(ctx, R.color.textSecondary));
            }

            // Async Thumbnail Loading
            String photoPath = report.getPhotoPath();
            holder.imgThumb.setTag(photoPath);
            holder.imgThumb.setImageResource(R.drawable.ic_empty_reports);

            if (photoPath != null && !photoPath.trim().isEmpty()) {
                final ImageView targetImg = holder.imgThumb;
                ImageUtils.loadBitmapAsync(photoPath, 200, 200, true, bitmap -> {
                    Object tag = targetImg.getTag();
                    if (photoPath.equals(tag)) {
                        if (bitmap != null) {
                            targetImg.setImageBitmap(bitmap);
                        } else {
                            targetImg.setImageResource(R.drawable.ic_empty_reports);
                        }
                    }
                });
            }
        }

        return convertView;
    }

    private void applyBadgeStyle(Context ctx, TextView tv, int textColorRes, int bgColorRes) {
        tv.setTextColor(ContextCompat.getColor(ctx, textColorRes));
        Drawable bg = ContextCompat.getDrawable(ctx, R.drawable.bg_badge_rounded);
        if (bg != null) {
            Drawable wrapped = DrawableCompat.wrap(bg.mutate());
            DrawableCompat.setTint(wrapped, ContextCompat.getColor(ctx, bgColorRes));
            tv.setBackground(wrapped);
        }
    }

    private String formatShortTime(String createdAt) {
        if (createdAt == null || createdAt.length() < 16) {
            return createdAt != null ? createdAt : "-";
        }
        return createdAt.substring(8, 10) + "/" + createdAt.substring(5, 7) + " " + createdAt.substring(11, 16);
    }
}
