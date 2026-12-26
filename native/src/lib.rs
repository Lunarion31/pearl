use jni::{JNIEnv, objects::JClass};
use objc2::{
    MainThreadMarker, Message,
    rc::{Retained, autoreleasepool},
    runtime::ProtocolObject,
};

use objc2_core_foundation::CGSize;
use objc2_foundation::NSString;
use objc2_metal::*;
use objc2_quartz_core::{CAMetalDrawable, CAMetalLayer};
use std::cell::RefCell;

type Obj<T> = Retained<ProtocolObject<T>>;
type Result<T> = std::result::Result<T, String>;
struct Renderer {
    layer: Retained<CAMetalLayer>,
    queue: Obj<dyn MTLCommandQueue>,
    pipeline: Obj<dyn MTLRenderPipelineState>,
}
impl Renderer {
    fn new(layer: &CAMetalLayer) -> Result<Self> {
        let device = MTLCreateSystemDefaultDevice().ok_or("No default Metal device")?;
        let queue = device
            .newCommandQueue()
            .ok_or("Command queue unavailable")?;
        let compile = |src: &str| -> Result<_> {
            let library = device
                .newLibraryWithSource_options_error(&NSString::from_str(src), None)
                .map_err(|e| e.to_string())?;
            library
                .newFunctionWithName(&NSString::from_str("main0"))
                .ok_or("Missing MSL entry point".into())
        };
        let desc = MTLRenderPipelineDescriptor::new();
        desc.setVertexFunction(Some(&*compile(include_str!("../../shaders/vert.metal"))?));
        desc.setFragmentFunction(Some(&*compile(include_str!("../../shaders/frag.metal"))?));
        let format = MTLPixelFormat::BGRA8Unorm;
        // Attachment zero is within Metal's fixed color array.
        unsafe { desc.colorAttachments().objectAtIndexedSubscript(0) }.setPixelFormat(format);
        let pipeline = device
            .newRenderPipelineStateWithDescriptor_error(&desc)
            .map_err(|e| e.to_string())?;
        let layer = layer.retain();
        layer.setDevice(Some(&device));
        layer.setPixelFormat(format);
        Ok(Self {
            layer,
            queue,
            pipeline,
        })
    }
    fn draw(&mut self, w: i32, h: i32) -> Result<()> {
        let size = CGSize::new(w.into(), h.into());
        if self.layer.drawableSize() != size {
            self.layer.setDrawableSize(size);
        }
        let drawable = self
            .layer
            .nextDrawable()
            .ok_or("Metal drawable timed out")?;
        let pass = MTLRenderPassDescriptor::new();
        // Same valid attachment index and format as the pipeline.
        let color = unsafe { pass.colorAttachments().objectAtIndexedSubscript(0) };
        color.setTexture(Some(&drawable.texture()));
        color.setLoadAction(MTLLoadAction::Clear);
        color.setStoreAction(MTLStoreAction::Store);
        color.setClearColor(MTLClearColor {
            red: 0.015,
            green: 0.025,
            blue: 0.05,
            alpha: 1.,
        });
        let cmd = self
            .queue
            .commandBuffer()
            .ok_or("Command buffer unavailable")?;
        let enc = cmd
            .renderCommandEncoderWithDescriptor(&pass)
            .ok_or("Encoder unavailable")?;
        enc.setRenderPipelineState(&self.pipeline);
        // Shader uses vertex_id 0..3 and has no external resources.
        unsafe {
            enc.drawPrimitives_vertexStart_vertexCount(MTLPrimitiveType::Triangle, 0, 3);
        }
        enc.endEncoding();
        cmd.presentDrawable(ProtocolObject::from_ref(&*drawable));
        cmd.commit();
        cmd.waitUntilCompleted();
        if cmd.status() != MTLCommandBufferStatus::Completed {
            return Err(format!("Metal submission failed: {:?}", cmd.error()));
        }
        Ok(())
    }
}
thread_local! {static STATE:RefCell<Option<Renderer>>=const{RefCell::new(None)};}

// Private Java caller supplies a live SDL CAMetalLayer on the Cocoa thread.
// Null releases the session before SDL destroys its view.
#[unsafe(no_mangle)]
extern "system" fn Java_dev_metalpearl_Probe_frame(
    mut env: JNIEnv,
    _class: JClass,
    layer_ptr: i64,
    w: i32,
    h: i32,
) {
    let result = std::panic::catch_unwind(|| {
        autoreleasepool(|_| {
            STATE.with_borrow_mut(|state| -> Result<()> {
                MainThreadMarker::new().ok_or("Launch with -XstartOnFirstThread")?;
                if layer_ptr == 0 {
                    *state = None;
                    return Ok(());
                }
                if state.is_none() {
                    // Borrow only during setup under the JNI lifetime contract above.
                    *state = Some(Renderer::new(unsafe {
                        &*(layer_ptr as *const CAMetalLayer)
                    })?);
                }
                state.as_mut().unwrap().draw(w, h)
            })
        })
    })
    .unwrap_or_else(|_| Err("Rust panic in Metal probe".into()));
    if let Err(message) = result {
        let _ = env.throw_new("java/lang/IllegalStateException", message);
    }
}

// Must match Startup.ABI. Raise both when a command changes shape.
const ABI: i32 = 12;

#[unsafe(no_mangle)]
extern "system" fn Java_dev_metalpearl_Metal_describe<'a>(
    env: JNIEnv<'a>,
    _class: JClass<'a>,
) -> jni::sys::jstring {
    let text = std::panic::catch_unwind(|| autoreleasepool(|_| describe()))
        .unwrap_or_else(|_| format!("{ABI}|unknown"));
    env.new_string(text)
        .map_or(std::ptr::null_mut(), |s| s.into_raw())
}

fn describe() -> String {
    let Some(d) = MTLCreateSystemDefaultDevice() else {
        return format!("{ABI}|none");
    };
    let family = (1..=20)
        .rev()
        .find(|n| d.supportsFamily(MTLGPUFamily(1000 + n)))
        .unwrap_or(0);
    format!(
        "{ABI}|{}, Apple family {family}, unified memory {}, largest buffer {} MiB",
        d.name(),
        d.hasUnifiedMemory(),
        d.maxBufferLength() >> 20
    )
}
mod game;
