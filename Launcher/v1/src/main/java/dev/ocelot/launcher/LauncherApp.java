package dev.ocelot.launcher;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

public final class LauncherApp {
    private static final Path LAUNCHER_HOME =
            Path.of(System.getProperty("user.home"), ".ocelot-launcher");
    private static final Path INSTANCE = LAUNCHER_HOME.resolve("instance");
    private static final Path CONFIG = LAUNCHER_HOME.resolve("launcher.properties");
    private final Properties settings = new Properties();
    private final MinecraftAuth auth = new MinecraftAuth();
    private final MinecraftInstaller installer = new MinecraftInstaller();
    private final ModrinthService modrinth = new ModrinthService();

    private JFrame frame;
    private JLabel status;
    private JLabel accountLabel;
    private JTextField clientIdField;
    private JButton signInButton;
    private JButton playButton;
    private volatile MinecraftAuth.Account account;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new LauncherApp().show());
    }

    private void show() {
        try {
            Files.createDirectories(LAUNCHER_HOME);
            if (Files.isRegularFile(CONFIG)) {
                try (var input = Files.newInputStream(CONFIG)) {
                    settings.load(input);
                }
            }
        } catch (IOException exception) {
            showError("Could not read launcher settings: " + exception.getMessage());
        }

        frame = new JFrame("Ocelot Launcher");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(760, 560);
        frame.setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBorder(BorderFactory.createEmptyBorder(18, 18, 14, 18));
        JLabel heading = new JLabel("OCELOT LAUNCHER");
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, 24f));
        root.add(heading, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Play", createPlayPanel());
        tabs.addTab("Modrinth", createModrinthPanel());
        root.add(tabs, BorderLayout.CENTER);

        status = new JLabel("Ready. Minecraft " + MinecraftInstaller.GAME_VERSION
                + " · Fabric " + MinecraftInstaller.LOADER_VERSION);
        root.add(status, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.setVisible(true);
    }

    private JPanel createPlayPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 14));
        panel.setBorder(BorderFactory.createEmptyBorder(22, 8, 8, 8));

        JLabel description = new JLabel("<html><div style='width:540px'>"
                + "<h2>Minecraft 26.2 with Fabric</h2>"
                + "<p>Includes Ocelot Client and Fabric API. Game files are installed in "
                + INSTANCE + " so your regular Minecraft installation remains unchanged.</p>"
                + "<p>Java 25 or newer is required.</p></div></html>");
        panel.add(description, BorderLayout.NORTH);

        JPanel accountPanel = new JPanel(new GridLayout(0, 1, 6, 6));
        accountPanel.setBorder(BorderFactory.createTitledBorder("Microsoft sign-in"));
        accountPanel.add(new JLabel("Microsoft OAuth public client ID"));
        clientIdField = new JTextField(settings.getProperty("microsoft.clientId", ""));
        accountPanel.add(clientIdField);
        accountLabel = new JLabel("Not signed in");
        accountPanel.add(accountLabel);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        signInButton = new JButton("Sign in with Microsoft");
        signInButton.addActionListener(event -> signIn());
        buttons.add(signInButton);
        playButton = new JButton("Install and Play");
        playButton.setEnabled(false);
        playButton.addActionListener(event -> launchGame());
        buttons.add(playButton);
        accountPanel.add(buttons);
        panel.add(accountPanel, BorderLayout.CENTER);
        return panel;
    }

    private JPanel createModrinthPanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 8, 8, 8));

        JComboBox<ModrinthService.ContentType> typeBox =
                new JComboBox<>(ModrinthService.ContentType.values());
        JTextField query = new JTextField();
        JButton searchButton = new JButton("Search");
        JPanel search = new JPanel(new BorderLayout(8, 0));
        search.add(typeBox, BorderLayout.WEST);
        search.add(query, BorderLayout.CENTER);
        search.add(searchButton, BorderLayout.EAST);
        panel.add(search, BorderLayout.NORTH);

        DefaultListModel<ModrinthService.Project> projectsModel = new DefaultListModel<>();
        JList<ModrinthService.Project> projects = new JList<>(projectsModel);
        projects.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane results = new JScrollPane(projects);
        results.setBorder(BorderFactory.createTitledBorder("Compatible Modrinth projects"));

        DefaultListModel<Path> installedModel = new DefaultListModel<>();
        JList<Path> installed = new JList<>(installedModel);
        installed.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane installedScroll = new JScrollPane(installed);
        installedScroll.setBorder(BorderFactory.createTitledBorder("Installed in this instance"));

        JTabbedPane contentTabs = new JTabbedPane();
        contentTabs.addTab("Browse", results);
        contentTabs.addTab("Installed", installedScroll);
        panel.add(contentTabs, BorderLayout.CENTER);

        JButton installButton = new JButton("Install selected");
        installButton.addActionListener(event -> {
            ModrinthService.Project project = projects.getSelectedValue();
            if (project == null) {
                setStatus("Select a Modrinth project first.");
                return;
            }
            ModrinthService.ContentType type = (ModrinthService.ContentType) typeBox.getSelectedItem();
            installButton.setEnabled(false);
            new SwingWorker<Path, Void>() {
                @Override
                protected Path doInBackground() throws Exception {
                    return modrinth.install(project, type, INSTANCE);
                }

                @Override
                protected void done() {
                    installButton.setEnabled(true);
                    try {
                        Path installedPath = get();
                        setStatus("Installed " + installedPath.getFileName());
                        refreshInstalled(type, installedModel);
                        contentTabs.setSelectedIndex(1);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        showError("Modrinth installation was interrupted.");
                    } catch (ExecutionException exception) {
                        showError("Could not install project: " + message(exception.getCause()));
                    }
                }
            }.execute();
        });

        JButton removeButton = new JButton("Remove selected");
        removeButton.addActionListener(event -> {
            Path selected = installed.getSelectedValue();
            if (selected == null) {
                setStatus("Select an installed file first.");
                return;
            }
            try {
                Path directory = INSTANCE.resolve(typeBox.getItemAt(typeBox.getSelectedIndex()).directory)
                        .toAbsolutePath().normalize();
                Path target = selected.toAbsolutePath().normalize();
                if (!target.getParent().equals(directory) || !Files.isRegularFile(target)) {
                    throw new IOException("Selected path is not a file in this instance's content folder.");
                }
                Files.delete(target);
                refreshInstalled((ModrinthService.ContentType) typeBox.getSelectedItem(), installedModel);
                setStatus("Removed " + target.getFileName());
            } catch (IOException exception) {
                showError("Could not remove selected file: " + exception.getMessage());
            }
        });

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.add(installButton);
        actions.add(removeButton);
        panel.add(actions, BorderLayout.SOUTH);

        searchButton.addActionListener(event -> {
            ModrinthService.ContentType type = (ModrinthService.ContentType) typeBox.getSelectedItem();
            String searchQuery = query.getText().trim();
            searchButton.setEnabled(false);
            setStatus("Searching Modrinth...");
            new SwingWorker<List<ModrinthService.Project>, Void>() {
                @Override
                protected List<ModrinthService.Project> doInBackground() throws Exception {
                    return modrinth.search(searchQuery, type);
                }

                @Override
                protected void done() {
                    searchButton.setEnabled(true);
                    projectsModel.clear();
                    try {
                        for (ModrinthService.Project project : get()) {
                            projectsModel.addElement(project);
                        }
                        setStatus("Found " + projectsModel.size() + " compatible projects.");
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        showError("Modrinth search was interrupted.");
                    } catch (ExecutionException exception) {
                        showError("Modrinth search failed: " + message(exception.getCause()));
                    }
                }
            }.execute();
        });
        typeBox.addActionListener(event ->
                refreshInstalled((ModrinthService.ContentType) typeBox.getSelectedItem(), installedModel));
        refreshInstalled((ModrinthService.ContentType) typeBox.getSelectedItem(), installedModel);
        return panel;
    }

    private void signIn() {
        String clientId = clientIdField.getText().trim();
        if (clientId.isEmpty()) {
            showError("Enter the client ID for your Microsoft OAuth application.");
            return;
        }
        settings.setProperty("microsoft.clientId", clientId);
        try (var output = Files.newOutputStream(CONFIG)) {
            settings.store(output, "Ocelot Launcher settings");
        } catch (IOException exception) {
            showError("Could not save launcher settings: " + exception.getMessage());
            return;
        }

        signInButton.setEnabled(false);
        accountLabel.setText("Signing in...");
        Thread worker = new Thread(() -> {
            try {
                MinecraftAuth.Account signedIn = auth.signIn(clientId, code -> showDeviceCode(code),
                        this::setStatus);
                SwingUtilities.invokeLater(() -> {
                    account = signedIn;
                    accountLabel.setText("Signed in as " + account.name());
                    playButton.setEnabled(true);
                    signInButton.setEnabled(true);
                });
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                showError("Microsoft sign-in was interrupted.");
            } catch (Exception exception) {
                showError("Microsoft sign-in failed: " + message(exception));
            } finally {
                SwingUtilities.invokeLater(() -> signInButton.setEnabled(true));
            }
        }, "microsoft-sign-in");
        worker.setDaemon(true);
        worker.start();
    }

    private void showDeviceCode(MinecraftAuth.DeviceCode code) {
        try {
            SwingUtilities.invokeAndWait(() -> JOptionPane.showMessageDialog(frame,
                    "Open " + code.verificationUri() + " in your browser and enter this code:\n\n"
                            + code.userCode(),
                    "Microsoft device sign-in", JOptionPane.INFORMATION_MESSAGE));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not display the Microsoft sign-in code.", exception);
        }
    }

    private void launchGame() {
        if (account == null) {
            showError("Sign in with a Minecraft account before launching.");
            return;
        }
        playButton.setEnabled(false);
        Thread worker = new Thread(() -> {
            try {
                MinecraftInstaller.InstallResult install = installer.prepare(INSTANCE, account, this::setStatus);
                Path log = LAUNCHER_HOME.resolve("game.log");
                new ProcessBuilder(install.command())
                        .directory(install.directory().toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
                        .start();
                setStatus("Minecraft started. Game output: " + log);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                showError("Game installation or launch was interrupted.");
            } catch (Exception exception) {
                showError("Could not install or launch Minecraft: " + message(exception));
            } finally {
                SwingUtilities.invokeLater(() -> playButton.setEnabled(account != null));
            }
        }, "minecraft-launch");
        worker.setDaemon(true);
        worker.start();
    }

    private void refreshInstalled(ModrinthService.ContentType type, DefaultListModel<Path> model) {
        if (type == null) {
            return;
        }
        model.clear();
        Path directory = INSTANCE.resolve(type.directory);
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> files = Files.list(directory)) {
            files.filter(Files::isRegularFile).sorted().forEach(model::addElement);
        } catch (IOException exception) {
            showError("Could not list installed content: " + exception.getMessage());
        }
    }

    private void setStatus(String message) {
        SwingUtilities.invokeLater(() -> {
            if (status != null) {
                status.setText(message);
            }
        });
    }

    private void showError(String message) {
        SwingUtilities.invokeLater(() -> {
            if (status != null) {
                status.setText(message);
            }
            JOptionPane.showMessageDialog(frame, message, "Ocelot Launcher", JOptionPane.ERROR_MESSAGE);
        });
    }

    private static String message(Throwable throwable) {
        return throwable == null || throwable.getMessage() == null
                ? "Unknown error"
                : throwable.getMessage();
    }
}
