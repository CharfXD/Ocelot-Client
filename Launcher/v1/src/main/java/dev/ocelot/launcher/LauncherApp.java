package dev.ocelot.launcher;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JFileChooser;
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
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.LayoutManager;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

public final class LauncherApp {
    private static final Color BACKGROUND = new Color(0x0B1220);
    private static final Color SURFACE = new Color(0x121D30);
    private static final Color FIELD = new Color(0x0E1828);
    private static final Color BORDER = new Color(0x26354C);
    private static final Color TEXT = new Color(0xE7EEF8);
    private static final Color MUTED = new Color(0x9BAFC8);
    private static final Color ACCENT = new Color(0x3B82F6);
    private static final Color ACCENT_HOVER = new Color(0x2563EB);
    private static final Path LAUNCHER_HOME =
            Path.of(System.getProperty("user.home"), ".ocelot-launcher");
    private static final Path DEFAULT_INSTANCE = LAUNCHER_HOME.resolve("instance");
    private static final Path CONFIG = LAUNCHER_HOME.resolve("launcher.properties");
    private final Properties settings = new Properties();
    private final MinecraftAuth auth = new MinecraftAuth();
    private final MinecraftInstaller installer = new MinecraftInstaller();
    private final ModrinthService modrinth = new ModrinthService();

    private JFrame frame;
    private JLabel status;
    private JLabel accountLabel;
    private JLabel gameDirectorySummary;
    private JTextField gameDirectoryField;
    private JComboBox<ModrinthService.ContentType> contentTypeBox;
    private DefaultListModel<Path> installedModel;
    private JButton signInButton;
    private JButton playButton;
    private Path instanceDirectory = DEFAULT_INSTANCE;
    private volatile MinecraftAuth.Account account;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new LauncherApp().show());
    }

    private void show() {
        configureTheme();
        try {
            loadSettings();
        } catch (IOException exception) {
            showError("Could not read launcher settings: " + exception.getMessage());
        }

        frame = new JFrame("Ocelot Launcher");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(820, 620));
        frame.setSize(940, 700);
        frame.setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(0, 16));
        root.setBackground(BACKGROUND);
        root.setBorder(BorderFactory.createEmptyBorder(22, 24, 16, 24));
        root.add(createHeader(), BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Play", createPlayPanel());
        tabs.addTab("Modrinth", createModrinthPanel());
        tabs.addTab("Settings", createSettingsPanel());
        tabs.setBackground(BACKGROUND);
        tabs.setForeground(TEXT);
        tabs.setFont(new Font("Segoe UI", Font.BOLD, 14));
        root.add(tabs, BorderLayout.CENTER);

        status = new JLabel("READY  |  MINECRAFT " + MinecraftInstaller.GAME_VERSION
                + "  |  FABRIC " + MinecraftInstaller.LOADER_VERSION);
        status.setForeground(MUTED);
        status.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        status.setBorder(new EmptyBorder(2, 4, 0, 0));
        root.add(status, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.setVisible(true);
    }

    private JPanel createHeader() {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setBackground(SURFACE);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                new EmptyBorder(15, 20, 15, 20)));

        JPanel brand = new JPanel(new GridLayout(0, 1, 0, 2));
        brand.setOpaque(false);
        JLabel name = new JLabel("OCELOT");
        name.setForeground(TEXT);
        name.setFont(new Font("Segoe UI", Font.BOLD, 24));
        JLabel subtitle = new JLabel("MINECRAFT LAUNCHER");
        subtitle.setForeground(MUTED);
        subtitle.setFont(new Font("Segoe UI", Font.BOLD, 10));
        brand.add(name);
        brand.add(subtitle);
        header.add(brand, BorderLayout.WEST);

        JLabel version = new JLabel("26.2  /  FABRIC");
        version.setForeground(new Color(0xBFDBFE));
        version.setFont(new Font("Segoe UI", Font.BOLD, 12));
        version.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(0x355D91)),
                new EmptyBorder(8, 12, 8, 12)));
        header.add(version, BorderLayout.EAST);
        return header;
    }

    private JPanel createPlayPanel() {
        JPanel panel = new JPanel(new GridLayout(0, 1, 14, 14));
        panel.setBackground(BACKGROUND);
        panel.setBorder(new EmptyBorder(18, 4, 4, 4));

        JPanel welcome = card(new BorderLayout(0, 8));
        JLabel title = heading("Your next world starts here");
        JLabel description = body("Minecraft " + MinecraftInstaller.GAME_VERSION
                + " with Fabric Loader " + MinecraftInstaller.LOADER_VERSION
                + ". Ocelot Client and Fabric API are installed automatically.");
        welcome.add(title, BorderLayout.NORTH);
        welcome.add(description, BorderLayout.CENTER);
        panel.add(welcome);

        JPanel accountPanel = card(new BorderLayout(0, 14));
        accountPanel.add(sectionTitle("MICROSOFT ACCOUNT",
                "Sign in with an account that owns Minecraft: Java Edition."), BorderLayout.NORTH);
        accountLabel = body("Not signed in");
        accountPanel.add(accountLabel, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        buttons.setOpaque(false);
        signInButton = new JButton("Sign in with Microsoft");
        styleButton(signInButton, false);
        signInButton.addActionListener(event -> signIn());
        buttons.add(signInButton);
        playButton = new JButton("Install and Play");
        styleButton(playButton, true);
        playButton.setEnabled(false);
        playButton.addActionListener(event -> launchGame());
        buttons.add(playButton);
        accountPanel.add(buttons, BorderLayout.SOUTH);
        panel.add(accountPanel);

        JPanel location = card(new BorderLayout(0, 10));
        location.add(sectionTitle("GAME DATA LOCATION",
                "Worlds, mods, packs, settings, versions, and assets are stored here."), BorderLayout.NORTH);
        gameDirectorySummary = body(instanceDirectory.toString());
        gameDirectorySummary.setToolTipText(instanceDirectory.toString());
        location.add(gameDirectorySummary, BorderLayout.CENTER);
        panel.add(location);
        return panel;
    }

    private JPanel createModrinthPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 14));
        panel.setBackground(BACKGROUND);
        panel.setBorder(new EmptyBorder(18, 4, 4, 4));

        contentTypeBox = new JComboBox<>(ModrinthService.ContentType.values());
        contentTypeBox.setBackground(FIELD);
        contentTypeBox.setForeground(TEXT);
        contentTypeBox.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        JTextField query = new JTextField();
        styleField(query);
        JButton searchButton = new JButton("Search");
        styleButton(searchButton, true);
        JPanel search = new JPanel(new BorderLayout(10, 0));
        search.setOpaque(false);
        search.add(contentTypeBox, BorderLayout.WEST);
        search.add(query, BorderLayout.CENTER);
        search.add(searchButton, BorderLayout.EAST);
        JPanel searchHeader = new JPanel(new BorderLayout(0, 10));
        searchHeader.setOpaque(false);
        searchHeader.add(sectionTitle("MODRINTH", "Find content built for Minecraft 26.2."), BorderLayout.NORTH);
        searchHeader.add(search, BorderLayout.SOUTH);
        panel.add(searchHeader, BorderLayout.NORTH);

        DefaultListModel<ModrinthService.Project> projectsModel = new DefaultListModel<>();
        JList<ModrinthService.Project> projects = new JList<>(projectsModel);
        projects.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        styleList(projects);
        JScrollPane results = new JScrollPane(projects);
        styleScrollPane(results);

        installedModel = new DefaultListModel<>();
        JList<Path> installed = new JList<>(installedModel);
        installed.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        styleList(installed);
        JScrollPane installedScroll = new JScrollPane(installed);
        styleScrollPane(installedScroll);

        JTabbedPane contentTabs = new JTabbedPane();
        contentTabs.addTab("Browse", results);
        contentTabs.addTab("Installed", installedScroll);
        contentTabs.setBackground(BACKGROUND);
        contentTabs.setForeground(TEXT);
        panel.add(contentTabs, BorderLayout.CENTER);

        JButton installButton = new JButton("Install selected");
        styleButton(installButton, true);
        installButton.addActionListener(event -> {
            ModrinthService.Project project = projects.getSelectedValue();
            if (project == null) {
                setStatus("Select a Modrinth project first.");
                return;
            }
            ModrinthService.ContentType type = (ModrinthService.ContentType) contentTypeBox.getSelectedItem();
            Path selectedInstance = instanceDirectory;
            installButton.setEnabled(false);
            new SwingWorker<Path, Void>() {
                @Override
                protected Path doInBackground() throws Exception {
                    return modrinth.install(project, type, selectedInstance);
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
        styleButton(removeButton, false);
        removeButton.addActionListener(event -> {
            Path selected = installed.getSelectedValue();
            if (selected == null) {
                setStatus("Select an installed file first.");
                return;
            }
            try {
                Path directory = instanceDirectory.resolve(
                                contentTypeBox.getItemAt(contentTypeBox.getSelectedIndex()).directory)
                        .toAbsolutePath().normalize();
                Path target = selected.toAbsolutePath().normalize();
                if (!target.getParent().equals(directory) || !Files.isRegularFile(target)) {
                    throw new IOException("Selected path is not a file in this instance's content folder.");
                }
                Files.delete(target);
                refreshInstalled((ModrinthService.ContentType) contentTypeBox.getSelectedItem(), installedModel);
                setStatus("Removed " + target.getFileName());
            } catch (IOException exception) {
                showError("Could not remove selected file: " + exception.getMessage());
            }
        });

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.add(installButton);
        actions.add(removeButton);
        panel.add(actions, BorderLayout.SOUTH);

        searchButton.addActionListener(event -> {
            ModrinthService.ContentType type = (ModrinthService.ContentType) contentTypeBox.getSelectedItem();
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
        contentTypeBox.addActionListener(event -> refreshInstalled(
                (ModrinthService.ContentType) contentTypeBox.getSelectedItem(), installedModel));
        refreshInstalled((ModrinthService.ContentType) contentTypeBox.getSelectedItem(), installedModel);
        return panel;
    }

    private JPanel createSettingsPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 14));
        panel.setBackground(BACKGROUND);
        panel.setBorder(new EmptyBorder(18, 4, 4, 4));

        JPanel location = card(new BorderLayout(0, 14));
        location.add(sectionTitle("MINECRAFT DATA FOLDER",
                "Choose where this launcher keeps your Minecraft instance."), BorderLayout.NORTH);

        gameDirectoryField = new JTextField(instanceDirectory.toString());
        styleField(gameDirectoryField);
        JButton browseButton = new JButton("Browse...");
        styleButton(browseButton, false);
        browseButton.addActionListener(event -> chooseGameDirectory());
        JPanel pathRow = new JPanel(new BorderLayout(10, 0));
        pathRow.setOpaque(false);
        pathRow.add(gameDirectoryField, BorderLayout.CENTER);
        pathRow.add(browseButton, BorderLayout.EAST);
        location.add(pathRow, BorderLayout.CENTER);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        controls.setOpaque(false);
        JButton defaultButton = new JButton("Use default");
        styleButton(defaultButton, false);
        defaultButton.addActionListener(event -> gameDirectoryField.setText(DEFAULT_INSTANCE.toString()));
        JButton saveButton = new JButton("Save location");
        styleButton(saveButton, true);
        saveButton.addActionListener(event -> saveGameDirectory());
        controls.add(defaultButton);
        controls.add(saveButton);
        location.add(controls, BorderLayout.SOUTH);

        JPanel note = card(new BorderLayout(0, 8));
        note.add(heading("Your worlds stay yours"), BorderLayout.NORTH);
        note.add(body("Changing this folder does not move or delete files from the previous location. "
                + "The selected folder is used for worlds, mods, texture packs, shaders, game settings, "
                + "versions, and assets. Launcher settings and logs stay in "
                + LAUNCHER_HOME + "."), BorderLayout.CENTER);

        JPanel content = new JPanel(new GridLayout(0, 1, 14, 14));
        content.setBackground(BACKGROUND);
        content.add(location);
        content.add(note);
        panel.add(content, BorderLayout.NORTH);
        return panel;
    }

    private void chooseGameDirectory() {
        Path current = Files.isDirectory(instanceDirectory) ? instanceDirectory : LAUNCHER_HOME;
        JFileChooser chooser = new JFileChooser(current.toFile());
        chooser.setDialogTitle("Choose Minecraft data folder");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            gameDirectoryField.setText(chooser.getSelectedFile().toPath().toAbsolutePath().normalize().toString());
        }
    }

    private void saveGameDirectory() {
        Path selected;
        try {
            String value = gameDirectoryField.getText().trim();
            if (value.isEmpty()) {
                showError("Choose a folder for Minecraft data.");
                return;
            }
            selected = Path.of(value).toAbsolutePath().normalize();
        } catch (InvalidPathException exception) {
            showError("That Minecraft data folder path is invalid: " + exception.getMessage());
            return;
        }

        if (Files.exists(selected) && !Files.isDirectory(selected)) {
            showError("The selected Minecraft data path is a file, not a folder.");
            return;
        }
        if (!Files.exists(selected)
                && JOptionPane.showConfirmDialog(frame,
                        "This folder does not exist. Create it?\n\n" + selected,
                        "Create Minecraft data folder", JOptionPane.YES_NO_OPTION)
                != JOptionPane.YES_OPTION) {
            return;
        }

        Path previous = instanceDirectory;
        try {
            Files.createDirectories(selected);
            persistSettings(selected);
        } catch (IOException exception) {
            showError("Could not save the Minecraft data folder: " + exception.getMessage());
            return;
        }
        instanceDirectory = selected;
        gameDirectoryField.setText(selected.toString());
        gameDirectorySummary.setText(selected.toString());
        gameDirectorySummary.setToolTipText(selected.toString());
        refreshInstalled((ModrinthService.ContentType) contentTypeBox.getSelectedItem(), installedModel);
        if (previous.equals(selected)) {
            setStatus("Minecraft data folder saved.");
        } else {
            setStatus("Data folder changed. Existing files were not moved from " + previous);
        }
    }

    private void loadSettings() throws IOException {
        Files.createDirectories(LAUNCHER_HOME);
        if (Files.isRegularFile(CONFIG)) {
            try (var input = Files.newInputStream(CONFIG)) {
                settings.load(input);
            }
        }
        String configuredDirectory = settings.getProperty("gameDirectory");
        if (configuredDirectory != null && !configuredDirectory.isBlank()) {
            try {
                instanceDirectory = Path.of(configuredDirectory).toAbsolutePath().normalize();
            } catch (InvalidPathException exception) {
                throw new IOException("The saved Minecraft data folder path is invalid.", exception);
            }
        }
        settings.remove("microsoft.clientId");
        persistSettings(instanceDirectory);
    }

    private void persistSettings(Path directory) throws IOException {
        settings.setProperty("gameDirectory", directory.toString());
        settings.remove("microsoft.clientId");
        try (var output = Files.newOutputStream(CONFIG)) {
            settings.store(output, "Ocelot Launcher settings");
        }
    }

    private void signIn() {
        if (!auth.isConfigured()) {
            showError("Set MICROSOFT_CLIENT_ID in MinecraftAuth.java, then rebuild the launcher.");
            return;
        }
        signInButton.setEnabled(false);
        accountLabel.setText("Signing in...");
        Thread worker = new Thread(() -> {
            try {
                MinecraftAuth.Account signedIn = auth.signIn(
                        code -> showDeviceCode(code), this::setStatus);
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
        Path selectedInstance = instanceDirectory;
        playButton.setEnabled(false);
        Thread worker = new Thread(() -> {
            try {
                MinecraftInstaller.InstallResult install =
                        installer.prepare(selectedInstance, account, this::setStatus);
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
        Path directory = instanceDirectory.resolve(type.directory);
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> files = Files.list(directory)) {
            files.filter(Files::isRegularFile).sorted().forEach(model::addElement);
        } catch (IOException exception) {
            showError("Could not list installed content: " + exception.getMessage());
        }
    }

    private static void configureTheme() {
        Font regular = new Font("Segoe UI", Font.PLAIN, 13);
        UIManager.put("Panel.background", BACKGROUND);
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("Label.font", regular);
        UIManager.put("Button.background", SURFACE);
        UIManager.put("Button.foreground", TEXT);
        UIManager.put("Button.font", regular);
        UIManager.put("TextField.background", FIELD);
        UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.caretForeground", TEXT);
        UIManager.put("ComboBox.background", FIELD);
        UIManager.put("ComboBox.foreground", TEXT);
        UIManager.put("List.background", FIELD);
        UIManager.put("List.foreground", TEXT);
        UIManager.put("List.selectionBackground", ACCENT);
        UIManager.put("List.selectionForeground", TEXT);
        UIManager.put("TabbedPane.background", BACKGROUND);
        UIManager.put("TabbedPane.foreground", MUTED);
        UIManager.put("TabbedPane.selected", SURFACE);
        UIManager.put("ScrollPane.background", SURFACE);
        UIManager.put("OptionPane.background", SURFACE);
        UIManager.put("OptionPane.messageForeground", TEXT);
    }

    private static JPanel card(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setBackground(SURFACE);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                new EmptyBorder(18, 20, 18, 20)));
        return panel;
    }

    private static JPanel sectionTitle(String title, String subtitle) {
        JPanel panel = new JPanel(new GridLayout(0, 1, 0, 5));
        panel.setOpaque(false);
        JLabel heading = new JLabel(title);
        heading.setForeground(new Color(0xBFDBFE));
        heading.setFont(new Font("Segoe UI", Font.BOLD, 12));
        panel.add(heading);
        panel.add(body(subtitle));
        return panel;
    }

    private static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(TEXT);
        label.setFont(new Font("Segoe UI", Font.BOLD, 20));
        return label;
    }

    private static JLabel body(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(MUTED);
        label.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        return label;
    }

    private static void styleButton(JButton button, boolean primary) {
        button.setFont(new Font("Segoe UI", Font.BOLD, 13));
        button.setForeground(TEXT);
        button.setBackground(primary ? ACCENT : FIELD);
        button.setBorder(new EmptyBorder(10, 16, 10, 16));
        button.setOpaque(true);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent event) {
                if (button.isEnabled() && primary) {
                    button.setBackground(ACCENT_HOVER);
                }
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent event) {
                button.setBackground(primary ? ACCENT : FIELD);
            }
        });
    }

    private static void styleField(JTextField field) {
        field.setBackground(FIELD);
        field.setForeground(TEXT);
        field.setCaretColor(TEXT);
        field.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                new EmptyBorder(9, 11, 9, 11)));
    }

    private static void styleList(JList<?> list) {
        list.setBackground(FIELD);
        list.setForeground(TEXT);
        list.setSelectionBackground(ACCENT);
        list.setSelectionForeground(TEXT);
        list.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        list.setBorder(new EmptyBorder(6, 8, 6, 8));
    }

    private static void styleScrollPane(JScrollPane scrollPane) {
        scrollPane.setBackground(FIELD);
        scrollPane.getViewport().setBackground(FIELD);
        scrollPane.setBorder(BorderFactory.createLineBorder(BORDER));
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
