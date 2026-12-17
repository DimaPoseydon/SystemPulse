package io.systempulse.app;

import io.systempulse.controller.MainController;
import io.systempulse.service.PulseService;
import java.nio.file.Path;
import java.util.List;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.*;
import javafx.scene.image.Image;
import javafx.stage.Stage;

public final class PulseApp extends Application {
  private PulseService service;
  private MainController controller;

  @Override
  public void init() throws Exception {
    service = new PulseService(Path.of(System.getProperty("pulse.home")));
    Runtime.getRuntime().addShutdownHook(new Thread(service::close, "shutdown"));
    Thread.setDefaultUncaughtExceptionHandler((thread, error) -> service.error(error));
  }

  @Override
  public void start(Stage stage) throws Exception {
    var loader = new FXMLLoader(getClass().getResource("/ui/shell.fxml"));
    controller = new MainController(stage, service);
    loader.setController(controller);
    Parent shell = loader.load();
    stage.setTitle("SystemPulse 1.3.1");
    for (var suffix : List.of("16", "32", "48", "64", ""))
      stage.getIcons().add(new Image(getClass().getResourceAsStream("/ui/mark" + suffix + ".png")));
    stage.setScene(new Scene(shell));
    controller.open();
    stage.show();
    service.monitor.start();
  }

  @Override
  public void stop() {
    if (controller != null) controller.dispose();
    service.close();
  }
}
