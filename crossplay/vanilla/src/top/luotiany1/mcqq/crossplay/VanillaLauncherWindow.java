package top.luotiany1.mcqq.crossplay;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.nio.file.Path;
import java.util.Arrays;
import javax.swing.*;

/** Desktop launcher only; gameplay UI stays inside Minecraft. */
final class VanillaLauncherWindow {
    private VanillaLauncherWindow() {}
    static void show() {
        SwingUtilities.invokeLater(() -> {
            var window = new JFrame("VanillaMaster " + VanillaMaster.VERSION);
            window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            var status = new JLabel("选择自己的原版客户端并接入，或使用完整游戏启动参数。");
            var tabs = new JTabbedPane();
            var clients = new JComboBox<VanillaAttach.Client>();
            var refresh = new JButton("刷新客户端");
            var attach = new JButton("接入所选客户端");
            var selection = new JPanel(new BorderLayout(8, 8));
            selection.add(new JLabel("仅列出同用户 Minecraft Java；原版 1.12.2 用 Java 8，现代版本用 Java 25。"), BorderLayout.NORTH);
            selection.add(clients, BorderLayout.CENTER);
            var actions = new JPanel(); actions.add(refresh); actions.add(attach); selection.add(actions, BorderLayout.SOUTH);
            refresh.addActionListener(event -> {
                clients.removeAllItems();
                try { VanillaAttach.clients().forEach(clients::addItem);
                    status.setText(clients.getItemCount() == 0 ? "未发现原版客户端。可刷新，或选择启动页。" : "选择客户端后点击接入；尚未加载 agent。");
                } catch (RuntimeException unavailable) { status.setText("无法列出客户端：" + unavailable.getClass().getSimpleName()); }
            });
            attach.addActionListener(event -> {
                var selected = (VanillaAttach.Client) clients.getSelectedItem();
                if (selected == null) { status.setText("请先刷新并选择自己的客户端。"); return; }
                attach.setEnabled(false); refresh.setEnabled(false); status.setText("正在接入所选客户端，等待游戏线程确认……");
                new SwingWorker<String, Void>() {
                    @Override protected String doInBackground() throws Exception { return VanillaAttach.attach(selected, VanillaLauncher.agentPath()); }
                    @Override protected void done() {
                        attach.setEnabled(true); refresh.setEnabled(true);
                        try { status.setText("已接入 Minecraft " + get() + "，游戏线程已确认 ready。"); }
                        catch (Exception failure) { status.setText("接入未完成：" + reason(failure)); }
                    }
                }.execute();
            });
            tabs.addTab("接入已启动客户端", selection);
            var java = new JTextField(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString());
            var classpath = new JTextField();
            var jvm = new JTextArea(4, 45);
            var game = new JTextArea(6, 45);
            var form = new JPanel(new GridLayout(0, 1, 4, 4));
            form.add(new JLabel("游戏 Java 可执行文件：1.12.2 选 Java 8，现代版本选 Java 25")); form.add(java);
            form.add(new JLabel("完整游戏 classpath（由现有启动器提供）")); form.add(classpath);
            form.add(new JLabel("JVM 参数：每行一个，保留路径空格；包括原生库路径/内存等")); form.add(new JScrollPane(jvm));
            form.add(new JLabel("游戏参数：每行一个，参数名与值各占一行；请勿分享账号令牌")); form.add(new JScrollPane(game));
            var launch = new JButton("使用 Java agent 启动原版客户端"); form.add(launch);
            launch.addActionListener(event -> {
                try {
                    var command = VanillaLauncher.routedCommand(Path.of(java.getText()), VanillaLauncher.agentPath(),
                            arguments(jvm.getText()), classpath.getText(), arguments(game.getText()));
                    var process = new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                    status.setText("已启动游戏进程 PID " + process.pid() + "；尚未确认游戏线程 ready。");
                } catch (Exception failure) { status.setText("启动失败：" + reason(failure)); }
            });
            tabs.addTab("显式启动", new JScrollPane(form));
            window.add(tabs, BorderLayout.CENTER); window.add(status, BorderLayout.SOUTH);
            window.setSize(760, 600); window.setLocationRelativeTo(null); window.setVisible(true);
        });
    }
    static java.util.List<String> arguments(String value) { return Arrays.stream(value.split("\\R", -1)).filter(line -> !line.isBlank()).toList(); }
    private static String reason(Throwable failure) {
        while (failure.getCause() != null) failure = failure.getCause();
        // Never show exception messages, which may echo launch arguments or account tokens.
        return failure.getClass().getSimpleName();
    }
}
