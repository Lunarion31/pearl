package dev.metalpearl;

import static org.lwjgl.sdl.SDLError.SDL_GetError;
import static org.lwjgl.sdl.SDLEvents.*;
import static org.lwjgl.sdl.SDLInit.*;
import static org.lwjgl.sdl.SDLMetal.*;
import static org.lwjgl.sdl.SDLVideo.*;

import com.mojang.renderpearl.api.device.BackendCreationException;
import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.system.MemoryStack;
import org.slf4j.LoggerFactory;

public final class Probe {
  private static native void frame(long layer, int width, int height);

  public static void run() {
    try {
      Startup.load();
    } catch (BackendCreationException e) {
      throw new IllegalStateException(e);
    }
    if (!SDL_Init(SDL_INIT_VIDEO)) throw new IllegalStateException(SDL_GetError());
    try {
      long window =
          SDL_CreateWindow(
              "MetalPearl",
              800,
              500,
              SDL_WINDOW_METAL | SDL_WINDOW_HIGH_PIXEL_DENSITY | SDL_WINDOW_RESIZABLE);
      if (window == 0) throw new IllegalStateException(SDL_GetError());
      try {
        long view = SDL_Metal_CreateView(window);
        if (view == 0) throw new IllegalStateException(SDL_GetError());
        try {
          render(window, SDL_Metal_GetLayer(view));
        } finally {
          try {
            frame(0, 0, 0);
          } finally {
            SDL_Metal_DestroyView(view);
          }
        }
      } finally {
        SDL_DestroyWindow(window);
      }
    } finally {
      SDL_Quit();
    }
  }

  private static void render(long window, long layer) {
    if (layer == 0) throw new IllegalStateException(SDL_GetError());
    var log = LoggerFactory.getLogger(Probe.class);
    int limit = Integer.getInteger("metalpearl.frames", 0);
    int count = 0, lastWidth = 0, lastHeight = 0;
    try (var stack = MemoryStack.stackPush()) {
      var event = SDL_Event.malloc(stack);
      var w = stack.mallocInt(1);
      var h = stack.mallocInt(1);
      while (limit == 0 || count < limit) {
        while (SDL_PollEvent(event)) {
          if (event.type() == SDL_EVENT_QUIT || event.type() == SDL_EVENT_WINDOW_CLOSE_REQUESTED)
            return;
        }
        if (!SDL_GetWindowSizeInPixels(window, w, h))
          throw new IllegalStateException(SDL_GetError());
        if (w.get(0) == 0
            || h.get(0) == 0
            || (SDL_GetWindowFlags(window) & SDL_WINDOW_MINIMIZED) != 0) {
          java.util.concurrent.locks.LockSupport.parkNanos(20_000_000);
          continue;
        }
        frame(layer, w.get(0), h.get(0));
        if (w.get(0) != lastWidth || h.get(0) != lastHeight)
          log.info("Metal submission completed width={} height={}", w.get(0), h.get(0));
        lastWidth = w.get(0);
        lastHeight = h.get(0);
        if (++count == 30 && limit > 30 && !SDL_SetWindowSize(window, 640, 400))
          throw new IllegalStateException(SDL_GetError());
      }
    }
    log.info("Metal probe completed frames={}", count);
  }
}
