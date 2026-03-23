package com.example.android_bysj_demo;

import android.util.Log;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 时间打点记录器
 * 用于记录关键操作的时间点，支持多个独立的追踪任务
 *
 * 使用示例：
 * 1. 开始追踪：
 *    TimeTracker.getInstance().startTask("video_decrypt", "视频解密流程");
 *
 * 2. 在关键位置打点：
 *    TimeTracker.getInstance().recordPoint("video_decrypt", "帧接收");
 *    TimeTracker.getInstance().recordPoint("video_decrypt", "解密开始");
 *    TimeTracker.getInstance().recordPoint("video_decrypt", "解密完成");
 *
 * 3. 结束追踪并打印结果：
 *    TimeTracker.getInstance().endTask("video_decrypt");
 *
 * 4. 获取耗时统计：
 *    TimeTracker.TaskReport report = TimeTracker.getInstance().getTaskReport("video_decrypt");
 */
public class TimeTracker {
    private static final String TAG = "TimeTracker";

    private static TimeTracker instance;

    // 存储所有追踪任务
    private Map<String, TaskTracker> tasks = new HashMap<>();

    private TimeTracker() {}

    /**
     * 获取单例实例
     */
    public static TimeTracker getInstance() {
        if (instance == null) {
            instance = new TimeTracker();
        }
        return instance;
    }

    /**
     * 开始一个追踪任务
     * @param taskId 任务ID，用于标识这个追踪任务
     * @param taskName 任务描述名称
     */
    public void startTask(String taskId, String taskName) {
        long startTime = System.nanoTime();
        TaskTracker tracker = new TaskTracker(taskId, taskName, startTime);
        tasks.put(taskId, tracker);
        Log.i(TAG, "[" + taskId + "] 开始追踪: " + taskName);
    }

    /**
     * 记录一个时间点
     * @param taskId 任务ID
     * @param pointName 时间点名称/描述
     */
    public void recordPoint(String taskId, String pointName) {
        TaskTracker tracker = tasks.get(taskId);
        if (tracker == null) {
            Log.w(TAG, "[" + taskId + "] 任务不存在，无法记录时间点: " + pointName);
            return;
        }

        long currentTime = System.nanoTime();
        TimePoint point = new TimePoint(pointName, currentTime);
        tracker.addPoint(point);

        // 计算与上一个点的间隔
        long elapsedUs = (currentTime - tracker.getLastTime()) / 1000;
        long totalUs = (currentTime - tracker.startTime) / 1000;

        Log.d(TAG, String.format("[%s] 打点: %s | 距上一点: %,d us | 总耗时: %,d us",
                taskId, pointName, elapsedUs, totalUs));
    }

    /**
     * 结束追踪任务并打印统计报告
     * @param taskId 任务ID
     */
    public void endTask(String taskId) {
        TaskTracker tracker = tasks.get(taskId);
        if (tracker == null) {
            Log.w(TAG, "[" + taskId + "] 任务不存在，无法结束");
            return;
        }

        long endTime = System.nanoTime();
        tracker.endTime = endTime;

        // 打印详细报告
        printReport(tracker);

        // 移除已完成任务
        tasks.remove(taskId);
    }

    /**
     * 获取任务报告（不结束任务）
     * @param taskId 任务ID
     * @return 任务报告
     */
    public TaskReport getTaskReport(String taskId) {
        TaskTracker tracker = tasks.get(taskId);
        if (tracker == null) {
            return null;
        }
        return new TaskReport(tracker);
    }

    /**
     * 打印所有活跃任务的简要信息
     */
    public void printAllTasks() {
        if (tasks.isEmpty()) {
            Log.d(TAG, "当前没有活跃的追踪任务");
            return;
        }

        Log.d(TAG, "========== 当前活跃任务列表 ==========");
        for (TaskTracker tracker : tasks.values()) {
            long elapsedUs = (System.nanoTime() - tracker.startTime) / 1000;
            Log.d(TAG, String.format("[%s] %s - 已运行: %,d us - 打点数: %d",
                    tracker.taskId, tracker.taskName, elapsedUs, tracker.points.size()));
        }
        Log.d(TAG, "=======================================");
    }

    /**
     * 清除所有任务
     */
    public void clearAll() {
        tasks.clear();
        Log.d(TAG, "已清除所有追踪任务");
    }

    /**
     * 清除指定任务
     */
    public void clearTask(String taskId) {
        tasks.remove(taskId);
        Log.d(TAG, "已清除任务: " + taskId);
    }

    // ========== 私有方法 ==========

    private void printReport(TaskTracker tracker) {
        Log.i(TAG, "========== 任务报告 ==========");
        Log.i(TAG, "任务ID: " + tracker.taskId);
        Log.i(TAG, "任务名称: " + tracker.taskName);
        Log.i(TAG, "总耗时: " + formatTime(tracker.endTime - tracker.startTime));
        Log.i(TAG, "打点数量: " + tracker.points.size());
        Log.i(TAG, "----------------------------");

        long lastTime = tracker.startTime;
        for (int i = 0; i < tracker.points.size(); i++) {
            TimePoint point = tracker.points.get(i);
            long elapsedUs = (point.time - lastTime) / 1000;
            long totalUs = (point.time - tracker.startTime) / 1000;

            Log.i(TAG, String.format("[%d] %s | 距上一点: %s | 总耗时: %s",
                    i + 1, point.name, formatTimeUs(elapsedUs), formatTimeUs(totalUs)));

            lastTime = point.time;
        }
        Log.i(TAG, "==============================");
    }

    private String formatTime(long nanos) {
        long us = nanos / 1000;
        long ms = us / 1000;
        long s = ms / 1000;

        if (s > 0) {
            return String.format("%ds %,dms %,dus", s, ms % 1000, us % 1000);
        } else if (ms > 0) {
            return String.format("%,dms %,dus", ms, us % 1000);
        } else {
            return String.format("%,dus", us);
        }
    }

    private String formatTimeUs(long us) {
        long ms = us / 1000;
        long s = ms / 1000;

        if (s > 0) {
            return String.format("%ds %,dms", s, ms % 1000);
        } else if (ms > 0) {
            return String.format("%,dms", ms);
        } else {
            return String.format("%,dus", us);
        }
    }

    // ========== 内部类 ==========

    /**
     * 追踪任务内部类
     */
    private static class TaskTracker {
        String taskId;
        String taskName;
        long startTime;
        long endTime;
        List<TimePoint> points = new ArrayList<>();

        TaskTracker(String taskId, String taskName, long startTime) {
            this.taskId = taskId;
            this.taskName = taskName;
            this.startTime = startTime;
        }

        void addPoint(TimePoint point) {
            points.add(point);
        }

        long getLastTime() {
            if (points.isEmpty()) {
                return startTime;
            }
            return points.get(points.size() - 1).time;
        }
    }

    /**
     * 时间点内部类
     */
    private static class TimePoint {
        String name;
        long time;

        TimePoint(String name, long time) {
            this.name = name;
            this.time = time;
        }
    }

    /**
     * 任务报告类
     */
    public static class TaskReport {
        public String taskId;
        public String taskName;
        public long totalNanos;
        public List<PointInfo> points;

        TaskReport(TaskTracker tracker) {
            this.taskId = tracker.taskId;
            this.taskName = tracker.taskName;
            this.totalNanos = tracker.endTime - tracker.startTime;
            this.points = new ArrayList<>();

            long lastTime = tracker.startTime;
            for (TimePoint point : tracker.points) {
                long elapsedNanos = point.time - lastTime;
                long totalNanosFromStart = point.time - tracker.startTime;
                points.add(new PointInfo(point.name, elapsedNanos, totalNanosFromStart));
                lastTime = point.time;
            }
        }

        /**
         * 获取总耗时（微秒）
         */
        public long getTotalUs() {
            return totalNanos / 1000;
        }

        /**
         * 获取总耗时（毫秒）
         */
        public long getTotalMs() {
            return getTotalUs() / 1000;
        }
    }

    /**
     * 时间点信息类
     */
    public static class PointInfo {
        public String name;
        public long elapsedNanos;      // 距上一个点的耗时（纳秒）
        public long totalNanos;        // 距开始的耗时（纳秒）

        PointInfo(String name, long elapsedNanos, long totalNanos) {
            this.name = name;
            this.elapsedNanos = elapsedNanos;
            this.totalNanos = totalNanos;
        }

        /**
         * 获取距上一个点的耗时（微秒）
         */
        public long getElapsedUs() {
            return elapsedNanos / 1000;
        }

        /**
         * 获取距开始的耗时（微秒）
         */
        public long getTotalUs() {
            return totalNanos / 1000;
        }

        @Override
        public String toString() {
            return String.format("%s | 距上一点: %,dus | 总耗时: %,dus",
                    name, getElapsedUs(), getTotalUs());
        }
    }
}
