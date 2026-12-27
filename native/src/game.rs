use super::*;
use jni::objects::{JByteBuffer, JLongArray};
use objc2::{runtime::NSObjectProtocol, sel};
use objc2_foundation::NSRange;
use std::{collections::HashMap, ffi::c_void, ptr::NonNull};

const INIT: i32 = 0;
const SHUTDOWN: i32 = 1;
const ATTACH: i32 = 2;
const CONFIGURE: i32 = 3;
const ACQUIRE: i32 = 4;
const BLIT: i32 = 5;
const PRESENT: i32 = 6;
const DETACH: i32 = 7;
const RELEASE: i32 = 8;
const TEXTURE: i32 = 9;
const VIEW: i32 = 10;
const SAMPLER: i32 = 11;
const SHADER: i32 = 12;
const LAYOUT: i32 = 13;
const ATTRIBUTE: i32 = 14;
const BLEND: i32 = 15;
const PIPELINE: i32 = 16;
const SUBMIT: i32 = 17;
const ATTACHMENT: i32 = 18;
const BEGIN_PASS: i32 = 19;
const END_PASS: i32 = 20;
const UPLOAD: i32 = 21;
const READBACK: i32 = 22;
const COPY: i32 = 23;
const VIEWPORT: i32 = 24;
const SCISSOR: i32 = 25;
const RESET_SCISSOR: i32 = 26;
const BIND_PIPELINE: i32 = 27;
const BIND_BUFFER: i32 = 28;
const BIND_TEXTURE: i32 = 29;
const DRAW: i32 = 30;
const FENCE: i32 = 31;
const POLL: i32 = 32;
const WAIT: i32 = 33;
const BUFFER: i32 = 34;
const WRITE_BUFFER: i32 = 35;
const BIND_TEXELS: i32 = 36;
const DRAW_STORED: i32 = 37;
const COLOR_TARGET: i32 = 38;
const MIPMAPS: i32 = 39;
const COMPUTE: i32 = 40;
const BEGIN_COMPUTE: i32 = 41;
const COMPUTE_TEXTURE: i32 = 42;
const DISPATCH: i32 = 43;
const CLEAR_AREA: i32 = 44;
const DRAW_MANY: i32 = 45;
const BIND_STORED: i32 = 46;
const WIPE: i32 = 47;
const REHEARSE: i32 = 48;
const MEMORY: i32 = 49;
const BIND_MEMORY: i32 = 50;
const PEEK: i32 = 51;
const LEAVE_PASS: i32 = 52;
// A load action of our own: the area CLEAR_AREA names is cleared, the rest is kept.
const CLEAR_PART: usize = 3;
// Texture uses the game has no name for. Its own stay below these.
const VOLUME: usize = 1 << 30;
const SHADER_WRITE: usize = 1 << 29;
const FRAMES: usize = 3;
const TARGETS: usize = 8;
const ARITY: [usize; 53] = [
    0, 0, 1, 3, 0, 1, 0, 0, 1, 6, 4, 6, 1, 3, 4, 7, 2, 0, 10, 0, 0, 9, 7, 9, 4, 4, 0, 4, 2, 3, 7,
    0, 1, 1, 0, 2, 5, 8, 2, 1, 4, 1, 3, 3, 4, 5, 3, 1, 9, 2, 2, 2,
    0,
];
// How many textures a shader can name on any Apple silicon Mac.
const TEXTURES: usize = 128;
// Where the textures are that shaders write. The others come with a sampler, in the shader or not.
const WRITTEN: std::ops::Range<usize> = 32..72;
type Texture = Obj<dyn MTLTexture>;
type Pipeline = Obj<dyn MTLRenderPipelineState>;
type Command = Obj<dyn MTLCommandBuffer>;
type Encoder = Obj<dyn MTLRenderCommandEncoder>;
type Compute = Obj<dyn MTLComputePipelineState>;
// Only the render thread advances this timeline. A single ordered Metal queue
// and retained-reference command buffers keep resources alive past Java close.
#[derive(Default)]
struct Timeline {
    pending: std::collections::VecDeque<(usize, Command)>,
    submitted: usize,
    completed: usize,
    slots: [usize; FRAMES],
    frame: usize,
    peak: usize,
    stalls: usize,
}
impl Timeline {
    fn retire(&mut self, through: usize) -> Result<()> {
        while let Some((serial, cmd)) = self.pending.front() {
            let status = cmd.status();
            if status != MTLCommandBufferStatus::Completed
                && status != MTLCommandBufferStatus::Error
            {
                if *serial > through {
                    break;
                }
                self.stalls += 1;
                cmd.waitUntilCompleted();
            }
            if cmd.status() != MTLCommandBufferStatus::Completed {
                return Err(format!(
                    "Metal submission {serial} failed: {:?}",
                    cmd.error()
                ));
            }
            self.completed = *serial;
            self.pending.pop_front();
        }
        Ok(())
    }
    fn enqueue(&mut self, cmd: Command) -> Result<()> {
        // Bound submissions even during non-presenting resource reloads.
        self.retire(self.submitted.saturating_sub(30))?;
        self.submitted += 1;
        cmd.commit();
        self.pending.push_back((self.submitted, cmd));
        Ok(())
    }
    fn begin(&mut self) -> Result<()> {
        self.retire(self.slots[self.frame % FRAMES])
    }
    fn presented(&mut self) {
        self.slots[self.frame % FRAMES] = self.submitted;
        self.frame += 1;
        self.peak = self
            .peak
            .max(self.slots.iter().filter(|&&x| x > self.completed).count());
    }
}
const UPLOAD_CAPACITY: usize = 8 * 1024 * 1024;
struct UploadRing {
    buffers: Vec<Obj<dyn MTLBuffer>>,
    cursor: std::cell::Cell<usize>,
}
impl UploadRing {
    fn new(device: &ProtocolObject<dyn MTLDevice>) -> Result<Self> {
        let buffers = (0..FRAMES)
            .map(|_| {
                device
                    .newBufferWithLength_options(
                        UPLOAD_CAPACITY,
                        MTLResourceOptions::StorageModeShared,
                    )
                    .ok_or("Frame upload allocation".to_string())
            })
            .collect::<Result<Vec<_>>>()?;
        Ok(Self {
            buffers,
            cursor: std::cell::Cell::new(0),
        })
    }
    // Always full, for threads that never draw.
    fn none() -> Self {
        Self {
            buffers: Vec::new(),
            cursor: std::cell::Cell::new(UPLOAD_CAPACITY),
        }
    }
    // Called only after Timeline::begin. Within a frame, never overwrite a
    // previously encoded range, even if a fence splits it across submissions.
    fn reserve(&self, frame: usize, len: usize) -> Option<(&ProtocolObject<dyn MTLBuffer>, usize)> {
        let offset = self.cursor.get().next_multiple_of(256);
        let end = offset.checked_add(len)?;
        if end > UPLOAD_CAPACITY || self.buffers.is_empty() {
            return None;
        }
        self.cursor.set(end);
        Some((&self.buffers[frame % FRAMES], offset))
    }
}
// A device copy of a RenderPearl buffer the CPU cannot map. After creation it
// changes only through WRITE_BUFFER blits, so the queue orders every update
// against the draws around it. Texel views live as long as the buffer.
struct Stored {
    gpu: Obj<dyn MTLBuffer>,
    views: HashMap<(usize, usize, usize), Texture>,
}
fn texel_size(format: usize) -> Result<usize> {
    match format {
        123 => Ok(16),
        14 => Ok(1),
        53 | 54 => Ok(4),
        _ => Err("Unsupported buffer format".into()),
    }
}
// Metal says that it runs four million groups at once. With more than this in a row it draws nothing
// at all and does not say so. Seen on macOS 27 with an M5 Pro.
const MESH_GROUPS: usize = 65_535;

struct Game {
    uploads: UploadRing,
    timeline: Timeline,
    device: Obj<dyn MTLDevice>,
    math: Retained<MTLCompileOptions>,
    queue: Obj<dyn MTLCommandQueue>,
    layer: Option<Retained<CAMetalLayer>>,
    drawable: Option<Obj<dyn CAMetalDrawable>>,
    screen: Pipeline,
    next: usize,
    textures: HashMap<usize, Texture>,
    buffers: HashMap<usize, Stored>,
    samplers: HashMap<usize, Obj<dyn MTLSamplerState>>,
    // For mesh shaders also how many groups may run at once, and how many threads each of them has.
    pipelines: HashMap<usize, (Pipeline, Obj<dyn MTLDepthStencilState>, Option<[usize; 2]>)>,
    // The mesh shader of the next pipeline, the numbers above for the current one, and whether there
    // ever was one. Only then its stage needs what the others get.
    mesh: Option<Obj<dyn MTLFunction>>,
    groups: Option<[usize; 2]>,
    meshes: bool,
    area: [f32; 2],
    // The program, its group size and the memory that stands in for what a group shares.
    computes: HashMap<usize, (Compute, MTLSize, Option<Obj<dyn MTLBuffer>>)>,
    compute: Option<(Obj<dyn MTLComputeCommandEncoder>, MTLSize)>,
    desc: Retained<MTLRenderPipelineDescriptor>,
    vertex: Retained<MTLVertexDescriptor>,
    pass: Retained<MTLRenderPassDescriptor>,
    cmd: Option<Command>,
    enc: Option<Encoder>,
    colors: [MTLPixelFormat; TARGETS],
    depth: MTLPixelFormat,
    // What to clear in the open pass once its area is known, and the pipelines that do it.
    partial: Partial,
    // What the open pass draws to, as ATTACHMENT was told.
    attached: Vec<[usize; 10]>,
    // Set once a pass is done that the next one may go on with.
    left: Option<Left>,
    wipes: HashMap<Wipe, (Pipeline, Obj<dyn MTLDepthStencilState>)>,
    w: usize,
    h: usize,
}
fn region(x: usize, y: usize, width: usize, height: usize) -> MTLRegion {
    MTLRegion {
        origin: MTLOrigin { x, y, z: 0 },
        size: MTLSize {
            width,
            height,
            depth: 1,
        },
    }
}
// CPU transfers are restricted to shared, uncompressed color textures.
// Validate the actual Metal texel size before passing JNI memory to Metal.
#[allow(clippy::too_many_arguments)]
fn transfer_size(
    t: &ProtocolObject<dyn MTLTexture>,
    mip: usize,
    x: usize,
    y: usize,
    w: usize,
    h: usize,
    stride: usize,
    bpp: usize,
) -> Result<usize> {
    let expected = match t.pixelFormat().0 {
        10 => 1,
        30 => 2,
        53 | 54 | 55 | 70 | 92 => 4,
        115 => 8,
        125 => 16,
        _ => return Err("Unsupported CPU transfer format".into()),
    };
    if mip >= t.mipmapLevelCount()
        || bpp != expected
        || stride < w
        || h == 0
        || w == 0
        || x.saturating_add(w) > (t.width() >> mip).max(1)
        || y.saturating_add(h) > (t.height() >> mip).max(1)
    {
        return Err("Invalid Metal transfer region or texel size".into());
    }
    stride
        .checked_mul(bpp)
        .and_then(|row| row.checked_mul(h - 1))
        .and_then(|prefix| prefix.checked_add(w * bpp))
        .ok_or("Transfer overflow".into())
}
/// Metal lists warnings in the order of the source. What stopped it matters more.
fn error_first(all: &str) -> String {
    let lines: Vec<&str> = all.lines().collect();
    match lines.iter().position(|line| line.contains(" error: ")) {
        // The line of the source and a mark below it follow.
        Some(at) => format!("{}\n{all}", lines[at..lines.len().min(at + 3)].join("\n")),
        None => all.into(),
    }
}

/// Shaders count only in textures of single whole numbers, and only macOS 14 lets them.
fn counted(format: usize) -> MTLTextureUsage {
    let whole = [MTLPixelFormat::R32Uint, MTLPixelFormat::R32Sint];
    if whole.contains(&MTLPixelFormat(format)) && objc2::available!(macos = 14.0) {
        MTLTextureUsage::ShaderAtomic
    } else {
        MTLTextureUsage::Unknown
    }
}

/// By default Metal assumes that no number is ever infinite or invalid. Shader packs count on both.
fn exact_enough() -> Retained<MTLCompileOptions> {
    let options = MTLCompileOptions::new();
    // For shaders that ask to put the same thing in the same place as another one.
    options.setPreserveInvariance(true);
    if options.respondsToSelector(sel!(setMathMode:)) {
        options.setMathMode(MTLMathMode::Relaxed);
    } else {
        // macOS 14 and older only know all or nothing.
        #[allow(deprecated)]
        options.setFastMathEnabled(false);
    }
    options
}

/// A pass nobody draws to any more, still open. Older versions of the game start one for each thing
/// they draw, and Metal would write everything out and read it back every time.
struct Left {
    attached: Vec<[usize; 10]>,
    enc: Obj<dyn MTLRenderCommandEncoder>,
}

/// Clears of only a part of their attachments. Metal's own always fill all of it.
#[derive(Default)]
struct Partial {
    colors: [Option<[f32; 4]>; TARGETS],
    depth: Option<(f32, u32)>,
}

/// The formats of a pass and which of its colors and depth a clear writes.
#[derive(Clone, Copy, PartialEq, Eq, Hash)]
struct Wipe {
    colors: [usize; TARGETS],
    depth: usize,
    written: [bool; TARGETS],
    writes_depth: bool,
}

/// What a shader has to write into a color format.
fn channel(format: usize) -> &'static str {
    match format {
        13 | 23 | 33 | 53 | 63 | 73 | 91 | 103 | 113 | 123 => "uint",
        14 | 24 | 34 | 54 | 64 | 74 | 104 | 114 | 124 => "int",
        _ => "float",
    }
}

impl Wipe {
    fn source(&self) -> String {
        let mut fields = String::new();
        let mut values = String::new();
        for slot in (0..TARGETS).filter(|slot| self.written[*slot]) {
            let kind = channel(self.colors[slot]);
            fields += &format!("{kind}4 c{slot} [[color({slot})]];");
            values += &format!("out.c{slot} = {kind}4(colors[{slot}]);");
        }
        let fragment = if fields.is_empty() {
            "fragment void fill() {}".into()
        } else {
            format!(
                "struct Out {{ {fields} }};
fragment Out fill(constant float4* colors [[buffer(0)]]) {{ Out out; {values} return out; }}"
            )
        };
        format!(
            "#include <metal_stdlib>
using namespace metal;
vertex float4 cover(uint i [[vertex_id]], constant float& depth [[buffer(0)]]) {{
    return float4(i == 1 ? 3 : -1, i == 2 ? 3 : -1, depth, 1);
}}
{fragment}"
        )
    }

    fn build(
        &self,
        device: &ProtocolObject<dyn MTLDevice>,
    ) -> Result<(Pipeline, Obj<dyn MTLDepthStencilState>)> {
        let library = device
            .newLibraryWithSource_options_error(&NSString::from_str(&self.source()), None)
            .map_err(|e| e.to_string())?;
        let desc = MTLRenderPipelineDescriptor::new();
        let function = |name| library.newFunctionWithName(&NSString::from_str(name));
        desc.setVertexFunction(function("cover").as_deref());
        desc.setFragmentFunction(function("fill").as_deref());
        for slot in 0..TARGETS {
            let color = unsafe { desc.colorAttachments().objectAtIndexedSubscript(slot) };
            color.setPixelFormat(MTLPixelFormat(self.colors[slot]));
            color.setWriteMask(if self.written[slot] {
                MTLColorWriteMask::All
            } else {
                MTLColorWriteMask::None
            });
        }
        desc.setDepthAttachmentPixelFormat(MTLPixelFormat(self.depth));
        let state = MTLDepthStencilDescriptor::new();
        state.setDepthCompareFunction(MTLCompareFunction::Always);
        state.setDepthWriteEnabled(self.writes_depth);
        if self.depth == 260 {
            desc.setStencilAttachmentPixelFormat(MTLPixelFormat(self.depth));
            if self.writes_depth {
                let stencil = MTLStencilDescriptor::new();
                stencil.setDepthStencilPassOperation(MTLStencilOperation::Replace);
                state.setFrontFaceStencil(Some(&stencil));
            }
        }
        Ok((
            device
                .newRenderPipelineStateWithDescriptor_error(&desc)
                .map_err(|e| e.to_string())?,
            device
                .newDepthStencilStateWithDescriptor(&state)
                .ok_or("Depth state")?,
        ))
    }
}

impl Game {
    /// A pipeline like the described one, with a mesh shader in the place of the vertex shader.
    fn mesh_pipeline(&self, mesh: &Obj<dyn MTLFunction>) -> Result<Pipeline> {
        let desc = MTLMeshRenderPipelineDescriptor::new();
        unsafe {
            desc.setMeshFunction(Some(mesh));
            desc.setFragmentFunction(self.desc.fragmentFunction().as_deref());
            for slot in 0..TARGETS {
                let color = self.desc.colorAttachments().objectAtIndexedSubscript(slot);
                desc.colorAttachments()
                    .setObject_atIndexedSubscript(Some(&color), slot);
            }
        }
        desc.setDepthAttachmentPixelFormat(self.desc.depthAttachmentPixelFormat());
        desc.setStencilAttachmentPixelFormat(self.desc.stencilAttachmentPixelFormat());
        self.device
            .newRenderPipelineStateWithMeshDescriptor_options_reflection_error(
                &desc,
                MTLPipelineOption::empty(),
                None,
            )
            .map_err(|e| e.to_string())
    }

    /// Runs three threads of the mesh shader for each triangle, which fetch its corners by themselves.
    /// The shader says how many triangles share a group. See Mesh.java for the numbers it gets.
    fn draw_mesh(
        &self,
        mode: usize,
        order: Option<(&ProtocolObject<dyn MTLBuffer>, usize, usize)>,
        [first, count, instances, base, start]: [usize; 5],
    ) -> Result<usize> {
        if MTLPrimitiveType(mode) != MTLPrimitiveType::Triangle {
            return Err("Mesh shaders only draw triangles".into());
        }
        let each = count / 3;
        let e = self.encoder()?;
        let one = MTLSize {
            width: 1,
            height: 1,
            depth: 1,
        };
        let [most, threads] = self.groups.ok_or("No mesh shader")?;
        let mut done = 0;
        let whole = (each * instances).div_ceil(threads / 3);
        while done < whole {
            let groups = most.min(whole - done);
            let wide = order.map_or(0, |(_, _, width)| width);
            let [w, h] = self.area.map(|side| side.to_bits() as i32);
            let numbers = [
                first as i32,
                each as i32,
                base as i32,
                start as i32,
                wide as i32,
                done as i32,
                (each * instances) as i32,
                0,
                w,
                h,
            ];
            // Metal copies the numbers before this returns. The index range was checked before.
            unsafe {
                e.setMeshBytes_length_atIndex(
                    NonNull::from(&numbers).cast(),
                    size_of_val(&numbers),
                    22,
                );
                match order {
                    Some((gpu, offset, _)) => {
                        e.setMeshBuffer_offset_atIndex(Some(gpu), offset, 24);
                    }
                    // It is not read then, but the shader still names it.
                    None => e.setMeshBytes_length_atIndex(NonNull::from(&numbers).cast(), 4, 24),
                }
            }
            e.drawMeshThreadgroups_threadsPerObjectThreadgroup_threadsPerMeshThreadgroup(
                MTLSize {
                    width: groups,
                    ..one
                },
                one,
                MTLSize {
                    width: threads,
                    ..one
                },
            );
            done += groups;
        }
        Ok(0)
    }

    fn new() -> Result<Self> {
        let mut game = Self::helper()?;
        game.uploads = UploadRing::new(&game.device)?;
        eprintln!("Pearl device {}", game.device.name());
        Ok(game)
    }
    /// For threads that only compile. Metal remembers what they made, and the
    /// render thread then gets the same thing at once.
    fn helper() -> Result<Self> {
        let device = MTLCreateSystemDefaultDevice().ok_or("Metal unavailable")?;
        let queue = device.newCommandQueue().ok_or("No queue")?;
        let src = NSString::from_str(include_str!("present.metal"));
        let lib = device
            .newLibraryWithSource_options_error(&src, None)
            .map_err(|e| e.to_string())?;
        let desc = MTLRenderPipelineDescriptor::new();
        desc.setVertexFunction(
            lib.newFunctionWithName(&NSString::from_str("screen"))
                .as_deref(),
        );
        desc.setFragmentFunction(
            lib.newFunctionWithName(&NSString::from_str("display"))
                .as_deref(),
        );
        // Metal always exposes attachment 0.
        unsafe { desc.colorAttachments().objectAtIndexedSubscript(0) }
            .setPixelFormat(MTLPixelFormat::BGRA8Unorm);
        let screen = device
            .newRenderPipelineStateWithDescriptor_error(&desc)
            .map_err(|e| e.to_string())?;
        Ok(Self {
            timeline: Timeline::default(),
            uploads: UploadRing::none(),
            device,
            math: exact_enough(),
            queue,
            screen,
            layer: None,
            drawable: None,
            next: 1,
            textures: HashMap::new(),
            buffers: HashMap::new(),
            samplers: HashMap::new(),
            pipelines: HashMap::new(),
            computes: HashMap::new(),
            compute: None,
            desc: MTLRenderPipelineDescriptor::new(),
            vertex: MTLVertexDescriptor::new(),
            mesh: None,
            groups: None,
            meshes: false,
            area: [1.; 2],
            pass: MTLRenderPassDescriptor::new(),
            cmd: None,
            enc: None,
            colors: [MTLPixelFormat::Invalid; TARGETS],
            depth: MTLPixelFormat::Invalid,
            partial: Partial::default(),
            attached: Vec::new(),
            left: None,
            wipes: HashMap::new(),
            w: 0,
            h: 0,
        })
    }
    fn alloc(&mut self) -> usize {
        self.next += 1;
        self.next
    }
    fn command(&mut self) -> Result<Command> {
        if let Some(cmd) = &self.cmd {
            return Ok(cmd.clone());
        }
        self.timeline.begin()?;
        let cmd = self.queue.commandBuffer().ok_or("Metal queue exhausted")?;
        self.cmd = Some(cmd.clone());
        Ok(cmd)
    }
    fn flush(&mut self) -> Result<()> {
        self.end_left();
        if self.enc.is_some() || self.compute.is_some() {
            return Err("Submission inside render pass".into());
        }
        if let Some(cmd) = self.cmd.take() {
            self.timeline.enqueue(cmd)?;
        }
        Ok(())
    }
    fn drain(&mut self) -> Result<()> {
        self.flush()?;
        self.timeline.retire(self.timeline.submitted)
    }
    // Copy into this frame's upload ring. Call only once the frame's slot has
    // been waited for, which command() guarantees.
    fn stage(&self, src: NonNull<c_void>, len: usize) -> Result<(Obj<dyn MTLBuffer>, usize)> {
        if let Some((gpu, offset)) = self.uploads.reserve(self.timeline.frame, len) {
            // Source is a JNI direct buffer of exactly len bytes. The ring
            // returns a disjoint, aligned, bounds-checked destination.
            unsafe {
                std::ptr::copy_nonoverlapping(
                    src.as_ptr().cast::<u8>(),
                    gpu.contents().as_ptr().cast::<u8>().add(offset),
                    len,
                );
            }
            return Ok((gpu.retain(), offset));
        }
        // Spill allocations are retained by their command buffer.
        let spill = unsafe {
            self.device.newBufferWithBytes_length_options(
                src,
                len,
                MTLResourceOptions::StorageModeShared,
            )
        };
        Ok((spill.ok_or("Metal buffer allocation")?, 0))
    }
    // Compiles MSL. The source is a JNI direct buffer of exactly len bytes.
    fn function(&self, src: NonNull<c_void>, len: usize) -> Result<Obj<dyn MTLFunction>> {
        let src =
            std::str::from_utf8(unsafe { std::slice::from_raw_parts(src.as_ptr().cast(), len) })
                .map_err(|e| e.to_string())?;
        let lib = self
            .device
            .newLibraryWithSource_options_error(&NSString::from_str(src), Some(&self.math))
            .map_err(|e| format!("{}\n{src}", error_first(&e.to_string())))?;
        lib.newFunctionWithName(&lib.functionNames().objectAtIndex(0))
            .ok_or("MSL entry".into())
    }
    /// Whether a pass goes on where the one before stopped: same places, and nothing is cleared.
    fn goes_on(&self) -> bool {
        self.left.as_ref().is_some_and(|left| {
            left.attached.len() == self.attached.len()
                && left.attached.iter().zip(&self.attached).all(|(a, b)| {
                    // Stored before, loaded now.
                    a[0] == b[0] && a[9] == b[9] && a[2] == 1 && b[1] == 1 && b[2] == 1
                })
        })
    }
    fn end_left(&mut self) {
        if let Some(left) = self.left.take() {
            left.enc.endEncoding();
        }
    }
    fn encoder(&self) -> Result<&ProtocolObject<dyn MTLRenderCommandEncoder>> {
        self.enc.as_deref().ok_or("Outside render pass".into())
    }
    fn texture(&self, id: usize) -> Result<&ProtocolObject<dyn MTLTexture>> {
        self.textures
            .get(&id)
            .map(|t| &**t)
            .ok_or(format!("Invalid texture {id}"))
    }
    fn run(
        &mut self,
        op: i32,
        a: &[usize],
        bytes: Option<NonNull<c_void>>,
        len: usize,
    ) -> Result<usize> {
        // These do not touch what is being encoded.
        if self.left.is_some()
            && !matches!(
                op,
                RELEASE
                    | TEXTURE
                    | VIEW
                    | SAMPLER
                    | SHADER
                    | LAYOUT
                    | ATTRIBUTE
                    | BLEND
                    | COLOR_TARGET
                    | BUFFER
                    | ATTACHMENT
                    | BEGIN_PASS
            )
        {
            self.end_left();
        }
        let f = |i: usize| f32::from_bits(a[i] as u32);
        let ptr = || bytes.ok_or("Missing direct buffer");
        // The Java bridge supplies RenderPearl-validated indices and ranges. Direct
        // memory is borrowed for this call only and copied before JNI returns.
        let buffer = || {
            unsafe {
                self.device.newBufferWithBytes_length_options(
                    ptr()?,
                    len,
                    MTLResourceOptions::StorageModeShared,
                )
            }
            .ok_or("Metal buffer allocation")
        };
        let stream = || self.stage(ptr()?, len);
        match op {
            ATTACH => {
                if a[0] == 0 {
                    return Err("No SDL Metal layer".into());
                }
                // SDL owns the view until surface close. Retain the borrowed layer.
                let layer = unsafe { (&*(a[0] as *const CAMetalLayer)).retain() };
                layer.setDevice(Some(&self.device));
                layer.setMaximumDrawableCount(FRAMES);
                layer.setPixelFormat(MTLPixelFormat::BGRA8Unorm);
                self.layer = Some(layer);
            }
            CONFIGURE => {
                self.drain()?;
                let layer = self.layer.as_ref().ok_or("Missing layer")?;
                layer.setDisplaySyncEnabled(a[2] != 0);
                layer.setDrawableSize(CGSize::new(a[0] as f64, a[1] as f64));
            }
            ACQUIRE => {
                self.timeline.begin()?;
                // Layers return nothing when no drawable frees up in time.
                self.drawable = self.layer.as_ref().ok_or("No layer")?.nextDrawable();
                return Ok(self.drawable.is_some() as usize);
            }
            BLIT => {
                let pass = MTLRenderPassDescriptor::new();
                let color = unsafe { pass.colorAttachments().objectAtIndexedSubscript(0) };
                color.setTexture(Some(&self.drawable.as_ref().unwrap().texture()));
                color.setLoadAction(MTLLoadAction::DontCare);
                color.setStoreAction(MTLStoreAction::Store);
                let cmd = self.command()?;
                let enc = cmd
                    .renderCommandEncoderWithDescriptor(&pass)
                    .ok_or("Screen encoder")?;
                enc.setRenderPipelineState(&self.screen);
                // Fullscreen shader reads texture zero and generates three vertices.
                unsafe {
                    enc.setFragmentTexture_atIndex(Some(self.texture(a[0])?), 0);
                    enc.drawPrimitives_vertexStart_vertexCount(MTLPrimitiveType::Triangle, 0, 3);
                }
                enc.endEncoding();
            }
            PRESENT => {
                let cmd = self.command()?;
                let d = self.drawable.take().ok_or("No drawable")?;
                cmd.presentDrawable(ProtocolObject::from_ref(&*d));
                self.flush()?;
                self.timeline.presented();
                self.uploads.cursor.set(0);
            }
            DETACH => {
                self.drain()?;
                self.drawable = None;
                self.layer = None;
            }
            RELEASE => {
                self.textures.remove(&a[0]);
                self.buffers.remove(&a[0]);
                self.samplers.remove(&a[0]);
                self.pipelines.remove(&a[0]);
                self.computes.remove(&a[0]);
            }
            TEXTURE => {
                let d = MTLTextureDescriptor::new();
                d.setPixelFormat(MTLPixelFormat(a[0]));
                if a[1..5].contains(&0)
                    || a[1].max(a[2]) > 16384
                    || a[3] > 2048
                    || a[4] > a[1].max(a[2]).ilog2() as usize + 1
                {
                    return Err(format!("Invalid texture extent {a:?}"));
                }
                // Dimensions are bounded above and the mip count fits the longest edge.
                unsafe {
                    d.setWidth(a[1]);
                }
                unsafe {
                    d.setHeight(a[2]);
                }
                unsafe {
                    d.setMipmapLevelCount(a[4]);
                }
                if a[5] & VOLUME != 0 {
                    if a[1].max(a[2]) > 2048 || a[4] != 1 || a[0] >= 250 {
                        return Err(format!("Invalid volume {a:?}"));
                    }
                    d.setTextureType(MTLTextureType::Type3D);
                    // The depth was bounded above with the other sides.
                    unsafe {
                        d.setDepth(a[3]);
                    }
                } else if a[5] & 16 != 0 {
                    d.setTextureType(MTLTextureType::TypeCube);
                } else if a[3] > 1 {
                    d.setTextureType(MTLTextureType::Type2DArray);
                    unsafe {
                        d.setArrayLength(a[3]);
                    }
                }
                d.setStorageMode(if a[0] >= 250 {
                    MTLStorageMode::Private
                } else {
                    MTLStorageMode::Shared
                });
                // Metal stops compressing textures that shaders write, so only those pay for it.
                d.setUsage(
                    MTLTextureUsage::ShaderRead
                        | MTLTextureUsage::RenderTarget
                        | MTLTextureUsage::PixelFormatView
                        | if a[5] & SHADER_WRITE != 0 {
                            MTLTextureUsage::ShaderWrite | counted(a[0])
                        } else {
                            MTLTextureUsage::Unknown
                        },
                );
                let t = self
                    .device
                    .newTextureWithDescriptor(&d)
                    .ok_or(format!("Texture allocation {a:?}"))?;
                let id = self.alloc();
                self.textures.insert(id, t);
                return Ok(id);
            }
            VIEW => {
                let t = self.texture(a[0])?;
                if a[1] + a[2] > t.mipmapLevelCount() {
                    return Err("Mip range".into());
                }
                // Views must survive closing the parent Java texture.
                let v = if a[1] == 0 && a[2] == t.mipmapLevelCount() {
                    self.textures[&a[0]].clone()
                } else {
                    unsafe {
                        t.newTextureViewWithPixelFormat_textureType_levels_slices(
                            t.pixelFormat(),
                            t.textureType(),
                            NSRange::new(a[1], a[2]),
                            NSRange::new(0, a[3]),
                        )
                    }
                    .ok_or("Texture view")?
                };
                let id = self.alloc();
                self.textures.insert(id, v);
                return Ok(id);
            }
            SAMPLER => {
                let d = MTLSamplerDescriptor::new();
                let mode = |x| {
                    if x == 0 {
                        MTLSamplerAddressMode::Repeat
                    } else {
                        MTLSamplerAddressMode::ClampToEdge
                    }
                };
                d.setSAddressMode(mode(a[0]));
                d.setTAddressMode(mode(a[1]));
                // Only volumes have a third direction, and those treat all alike.
                d.setRAddressMode(mode(a[0]));
                d.setMinFilter(MTLSamplerMinMagFilter(a[2]));
                d.setMagFilter(MTLSamplerMinMagFilter(a[3]));
                d.setMipFilter(MTLSamplerMipFilter(a[2] + 1));
                d.setLodMaxClamp(a[4] as f32);
                // Shadow maps: 1 where the asked depth is no farther than the stored one.
                if a[5] != 0 {
                    d.setCompareFunction(MTLCompareFunction::LessEqual);
                }
                let sampler = self
                    .device
                    .newSamplerStateWithDescriptor(&d)
                    .ok_or("Sampler")?;
                let id = self.alloc();
                self.samplers.insert(id, sampler);
                return Ok(id);
            }
            SHADER => {
                let fun = self.function(ptr()?, len)?;
                if fun.functionType() == MTLFunctionType::Mesh {
                    self.mesh = Some(fun);
                } else if a[0] == 0 {
                    // One may be left from a pipeline that failed halfway.
                    self.mesh = None;
                    self.desc.setVertexFunction(Some(&fun))
                } else {
                    self.desc.setFragmentFunction(Some(&fun))
                }
            }
            LAYOUT => {
                if a[0] >= 8 {
                    return Err("Vertex slot".into());
                }
                unsafe {
                    let layout = self.vertex.layouts().objectAtIndexedSubscript(23 + a[0]);
                    layout.setStride(a[1]);
                    layout.setStepFunction(if a[2] > 0 {
                        MTLVertexStepFunction::PerInstance
                    } else {
                        MTLVertexStepFunction::PerVertex
                    });
                    layout.setStepRate(a[2].max(1));
                }
            }
            ATTRIBUTE => {
                if a[0] >= 31 || a[1] >= 8 {
                    return Err("Attribute index".into());
                }
                unsafe {
                    let attr = self.vertex.attributes().objectAtIndexedSubscript(a[0]);
                    attr.setFormat(MTLVertexFormat(a[3]));
                    attr.setOffset(a[2]);
                    attr.setBufferIndex(23 + a[1]);
                }
            }
            BLEND => {
                if a[6] >= TARGETS {
                    return Err("Blend target".into());
                }
                let c = unsafe { self.desc.colorAttachments().objectAtIndexedSubscript(a[6]) };
                c.setBlendingEnabled(true);
                c.setSourceRGBBlendFactor(MTLBlendFactor(a[0]));
                c.setDestinationRGBBlendFactor(MTLBlendFactor(a[1]));
                c.setRgbBlendOperation(MTLBlendOperation(a[2]));
                c.setSourceAlphaBlendFactor(MTLBlendFactor(a[3]));
                c.setDestinationAlphaBlendFactor(MTLBlendFactor(a[4]));
                c.setAlphaBlendOperation(MTLBlendOperation(a[5]));
            }
            COLOR_TARGET => {
                if a[0] >= TARGETS {
                    return Err("Color target".into());
                }
                unsafe { self.desc.colorAttachments().objectAtIndexedSubscript(a[0]) }
                    .setWriteMask(MTLColorWriteMask(a[1]));
            }
            PIPELINE => {
                // Formats come from the open pass, which every pipeline must match.
                for (slot, format) in self.colors.iter().enumerate() {
                    unsafe { self.desc.colorAttachments().objectAtIndexedSubscript(slot) }
                        .setPixelFormat(*format);
                }
                self.desc.setDepthAttachmentPixelFormat(self.depth);
                if self.depth.0 == 260 {
                    self.desc.setStencilAttachmentPixelFormat(self.depth);
                }
                self.desc.setVertexDescriptor(Some(&self.vertex));
                let (p, groups) = match self.mesh.take() {
                    Some(mesh) => {
                        let p = self.mesh_pipeline(&mesh)?;
                        let groups = p.maxTotalThreadgroupsPerMeshGrid().clamp(1, MESH_GROUPS);
                        let threads = p.maxTotalThreadsPerMeshThreadgroup();
                        if threads < 3 || threads % 3 != 0 {
                            return Err(format!("A mesh shader with groups of {threads}"));
                        }
                        self.meshes = true;
                        (p, Some([groups, threads]))
                    }
                    None => (
                        self.device
                            .newRenderPipelineStateWithDescriptor_error(&self.desc)
                            .map_err(|e| e.to_string())?,
                        None,
                    ),
                };
                self.desc = MTLRenderPipelineDescriptor::new();
                self.vertex = MTLVertexDescriptor::new();
                let d = MTLDepthStencilDescriptor::new();
                d.setDepthCompareFunction(MTLCompareFunction(a[0]));
                d.setDepthWriteEnabled(a[1] != 0);
                let depth = self
                    .device
                    .newDepthStencilStateWithDescriptor(&d)
                    .ok_or("Depth state")?;
                let id = self.alloc();
                self.pipelines.insert(id, (p, depth, groups));
                return Ok(id);
            }
            REHEARSE => {
                // Without a pass, someone has to say what pipelines will draw to.
                if !self.uploads.buffers.is_empty() {
                    return Err("Rehearsal on the device thread".into());
                }
                for (color, format) in self.colors.iter_mut().zip(a) {
                    *color = MTLPixelFormat(*format);
                }
                self.depth = MTLPixelFormat(a[TARGETS]);
                // An earlier failure may have left half a description.
                self.desc = MTLRenderPipelineDescriptor::new();
                self.vertex = MTLVertexDescriptor::new();
            }
            SUBMIT | FENCE => {
                self.flush()?;
                return Ok(self.timeline.submitted);
            }
            POLL | WAIT => {
                if a[0] > self.timeline.submitted {
                    return Err("Invalid fence serial".into());
                }
                self.timeline.retire(if op == WAIT { a[0] } else { 0 })?;
                return Ok(usize::from(self.timeline.completed >= a[0]));
            }
            ATTACHMENT => {
                self.attached.push(a.try_into().unwrap());
                let t = self.textures.get(&a[0]).ok_or("Missing attachment")?;
                self.w = t.width();
                self.h = t.height();
                // A pass that asks for no part of it draws to all of it.
                self.area = [self.w as f32, self.h as f32];
                let partly = a[1] == CLEAR_PART;
                let action = if partly {
                    MTLLoadAction::Load
                } else {
                    MTLLoadAction(a[1])
                };
                if t.pixelFormat().0 >= 250 {
                    self.depth = t.pixelFormat();
                    let d = self.pass.depthAttachment();
                    d.setTexture(Some(t));
                    d.setLoadAction(action);
                    d.setStoreAction(MTLStoreAction(a[2]));
                    d.setClearDepth(f(7) as f64);
                    if self.depth.0 == 260 {
                        let s = self.pass.stencilAttachment();
                        s.setTexture(Some(t));
                        s.setLoadAction(action);
                        s.setStoreAction(MTLStoreAction(a[2]));
                        s.setClearStencil(a[8] as u32);
                    }
                    if partly {
                        self.partial.depth = Some((f(7), a[8] as u32));
                    }
                } else {
                    let slot = a[9];
                    if slot >= TARGETS || self.colors[slot] != MTLPixelFormat::Invalid {
                        return Err(format!("Color attachment slot {slot}"));
                    }
                    self.colors[slot] = t.pixelFormat();
                    let c = unsafe { self.pass.colorAttachments().objectAtIndexedSubscript(slot) };
                    c.setTexture(Some(t));
                    c.setLoadAction(action);
                    c.setStoreAction(MTLStoreAction(a[2]));
                    c.setClearColor(MTLClearColor {
                        red: f(3) as f64,
                        green: f(4) as f64,
                        blue: f(5) as f64,
                        alpha: f(6) as f64,
                    });
                    if partly {
                        self.partial.colors[slot] = Some([f(3), f(4), f(5), f(6)]);
                    }
                }
            }
            BEGIN_PASS => {
                if self.goes_on() {
                    let enc = self.left.take().unwrap().enc;
                    enc.setViewport(MTLViewport {
                        originX: 0.0,
                        originY: 0.0,
                        width: self.w as f64,
                        height: self.h as f64,
                        znear: 0.0,
                        zfar: 1.0,
                    });
                    self.enc = Some(enc);
                    return Ok(1);
                }
                self.end_left();
                let cmd = self.command()?;
                self.enc = Some(
                    cmd.renderCommandEncoderWithDescriptor(&self.pass)
                        .ok_or("Metal render pass")?,
                );
            }
            CLEAR_AREA => {
                let partial = std::mem::take(&mut self.partial);
                let wipe = Wipe {
                    colors: self.colors.map(|format| format.0),
                    depth: self.depth.0,
                    written: partial.colors.map(|color| color.is_some()),
                    writes_depth: partial.depth.is_some(),
                };
                let (x, y, width, height) = (a[0], a[1], a[2], a[3]);
                if x + width > self.w || y + height > self.h {
                    return Err("Invalid clear area".into());
                }
                if width == 0 || height == 0 {
                    return Ok(0);
                }
                if !self.wipes.contains_key(&wipe) {
                    let built = wipe.build(&self.device)?;
                    self.wipes.insert(wipe, built);
                }
                let (pipeline, state) = &self.wipes[&wipe];
                let e = self.encoder()?;
                let mut colors = partial.colors.map(|color| color.unwrap_or_default());
                let (mut depth, stencil) = partial.depth.unwrap_or_default();
                e.setRenderPipelineState(pipeline);
                e.setDepthStencilState(Some(state));
                e.setStencilReferenceValue(stencil);
                e.setScissorRect(MTLScissorRect {
                    x,
                    y,
                    width,
                    height,
                });
                unsafe {
                    e.setVertexBytes_length_atIndex(NonNull::from(&mut depth).cast(), 4, 0);
                    e.setFragmentBytes_length_atIndex(
                        NonNull::from(&mut colors).cast(),
                        size_of_val(&colors),
                        0,
                    );
                    e.drawPrimitives_vertexStart_vertexCount(MTLPrimitiveType::Triangle, 0, 3);
                }
            }
            END_PASS | LEAVE_PASS => {
                let enc = self.enc.take().ok_or("Missing pass")?;
                let attached = std::mem::take(&mut self.attached);
                if op == LEAVE_PASS {
                    self.left = Some(Left { attached, enc });
                } else {
                    enc.endEncoding();
                }
                self.partial = Partial::default();

                self.pass = MTLRenderPassDescriptor::new();
                self.colors = [MTLPixelFormat::Invalid; TARGETS];
                self.depth = MTLPixelFormat::Invalid;
            }
            UPLOAD => {
                let t = self.texture(a[0])?;
                if a[6] == 0 || a[5] == 0 {
                    return Ok(0);
                }
                if transfer_size(t, a[1], a[3], a[4], a[5], a[6], a[7], a[8])? > len {
                    return Err(format!("Short texture source {len} {a:?}"));
                }
                // A volume's layers are its depth.
                let volume = t.textureType() == MTLTextureType::Type3D;
                if volume && a[2] >= t.depth() {
                    return Err(format!("Invalid volume layer {a:?}"));
                }
                // Stage only the requested rows. CPU replaceRegion would race
                // older in-flight draws sampling this texture (e.g. animated water).
                let row = a[5] * a[8];
                let pitch = row.next_multiple_of(256);
                let size = pitch * a[6];
                let staging = self
                    .device
                    .newBufferWithLength_options(size, MTLResourceOptions::StorageModeShared)
                    .ok_or("Metal upload staging")?;
                let src = ptr()?.as_ptr().cast::<u8>();
                let dst = staging.contents().as_ptr().cast::<u8>();
                // transfer_size validated the last readable row, and pitch >= row.
                for y in 0..a[6] {
                    unsafe {
                        std::ptr::copy_nonoverlapping(
                            src.add(y * a[7] * a[8]),
                            dst.add(y * pitch),
                            row,
                        );
                    }
                }
                let cmd = self.command()?;
                let blit = cmd.blitCommandEncoder().ok_or("Upload encoder")?;
                let mut r = region(a[3], a[4], a[5], a[6]);
                let mut slice = a[2];
                if volume {
                    (slice, r.origin.z) = (0, a[2]);
                }
                // The validated mip rectangle fits the destination. Metal retains staging.
                unsafe {
                    blit.copyFromBuffer_sourceOffset_sourceBytesPerRow_sourceBytesPerImage_sourceSize_toTexture_destinationSlice_destinationLevel_destinationOrigin(&staging,0,pitch,0,r.size,self.texture(a[0])?,slice,a[1],r.origin);
                }
                blit.endEncoding();
            }
            READBACK => {
                self.drain()?;
                let t = self.texture(a[0])?;
                if transfer_size(t, a[1], a[2], a[3], a[4], a[5], a[4], a[6])? > len {
                    return Err("Short readback".into());
                }
                unsafe {
                    t.getBytes_bytesPerRow_fromRegion_mipmapLevel(
                        ptr()?,
                        a[4] * a[6],
                        region(a[2], a[3], a[4], a[5]),
                        a[1],
                    )
                }
            }
            COPY => {
                let cmd = self.command()?;
                let b = cmd.blitCommandEncoder().ok_or("Blit")?;
                let r = region(a[5], a[6], a[7], a[8]);
                unsafe {
                    b.copyFromTexture_sourceSlice_sourceLevel_sourceOrigin_sourceSize_toTexture_destinationSlice_destinationLevel_destinationOrigin(self.texture(a[0])?,0,a[2],r.origin,r.size,self.texture(a[1])?,0,a[2],MTLOrigin{x:a[3],y:a[4],z:0})
                }
                b.endEncoding();
            }
            MIPMAPS => {
                if self.enc.is_some() {
                    return Err("Mipmaps inside render pass".into());
                }
                let t = self.texture(a[0])?;
                // Metal aborts on a texture with a single level.
                if t.mipmapLevelCount() < 2 || t.pixelFormat().0 >= 250 {
                    return Err("No mip levels to fill".into());
                }
                let cmd = self.command()?;
                let b = cmd.blitCommandEncoder().ok_or("Mipmap encoder")?;
                b.generateMipmapsForTexture(self.texture(a[0])?);
                b.endEncoding();
            }
            // Sets every texel of a color texture to zero, in all layers.
            WIPE => {
                if self.enc.is_some() || self.compute.is_some() {
                    return Err("Wipe inside another pass".into());
                }
                let t = self.texture(a[0])?;
                if t.pixelFormat().0 >= 250 || t.mipmapLevelCount() > 1 {
                    return Err("Only plain color textures can be wiped".into());
                }
                let layers = match t.textureType() {
                    MTLTextureType::Type3D => t.depth(),
                    _ => t.arrayLength(),
                };
                let pass = MTLRenderPassDescriptor::new();
                // The first of the eight slots always exists, and the layers were counted above.
                let color = unsafe { pass.colorAttachments().objectAtIndexedSubscript(0) };
                color.setTexture(Some(t));
                color.setLoadAction(MTLLoadAction::Clear);
                color.setStoreAction(MTLStoreAction::Store);
                color.setClearColor(MTLClearColor {
                    red: 0.,
                    green: 0.,
                    blue: 0.,
                    alpha: 0.,
                });
                if layers > 1 {
                    pass.setRenderTargetArrayLength(layers);
                }
                self.command()?
                    .renderCommandEncoderWithDescriptor(&pass)
                    .ok_or("Wipe encoder")?
                    .endEncoding();
            }
            COMPUTE => {
                let size = MTLSize {
                    width: a[0],
                    height: a[1],
                    depth: a[2],
                };
                let fun = self.function(ptr()?, len)?;
                let state = self
                    .device
                    .newComputePipelineStateWithFunction_error(&fun)
                    .map_err(|e| e.to_string())?;
                let most = self.device.maxThreadsPerThreadgroup();
                if a[..3].contains(&0)
                    || a[0] > most.width
                    || a[1] > most.height
                    || a[2] > most.depth
                    || a[3] > 1 << 24
                    || a[0] * a[1] * a[2] > state.maxTotalThreadsPerThreadgroup()
                {
                    return Err(format!("Invalid compute group {a:?}"));
                }
                let shared = if a[3] == 0 {
                    None
                } else {
                    Some(
                        self.device
                            .newBufferWithLength_options(
                                a[3],
                                MTLResourceOptions::StorageModePrivate,
                            )
                            .ok_or("Compute memory")?,
                    )
                };
                let id = self.alloc();
                self.computes.insert(id, (state, size, shared));
                return Ok(id);
            }
            BEGIN_COMPUTE => {
                if self.enc.is_some() || self.compute.is_some() {
                    return Err("Compute inside another pass".into());
                }
                let (state, size, shared) =
                    self.computes.get(&a[0]).ok_or("Compute released")?.clone();
                let cmd = self.command()?;
                let (values, offset) = self.stage(ptr()?, len)?;
                let e = cmd.computeCommandEncoder().ok_or("Compute encoder")?;
                e.setComputePipelineState(&state);
                // The staged copy holds all values the program may read.
                unsafe {
                    e.setBuffer_offset_atIndex(Some(&values), offset, 16);
                    if let Some(shared) = &shared {
                        e.setBuffer_offset_atIndex(Some(shared), 0, 17);
                    }
                }
                self.compute = Some((e, size));
            }
            COMPUTE_TEXTURE => {
                let (e, _) = self.compute.as_ref().ok_or("Outside compute pass")?;
                let t = self.texture(a[1])?;
                if a[0] >= if a[2] == 0 { TEXTURES } else { 16 } {
                    return Err("Texture slot".into());
                }
                if a[2] == 0
                    && WRITTEN.contains(&a[0])
                    && !t.usage().contains(MTLTextureUsage::ShaderWrite)
                {
                    return Err("The texture cannot be written by shaders".into());
                }
                unsafe {
                    e.setTexture_atIndex(Some(t), a[0]);
                    if a[2] != 0 {
                        let s = self.samplers.get(&a[2]).ok_or("Sampler released")?;
                        e.setSamplerState_atIndex(Some(s), a[0]);
                    }
                }
            }
            DISPATCH => {
                let (e, size) = self.compute.take().ok_or("Outside compute pass")?;
                if !a.contains(&0) {
                    e.dispatchThreadgroups_threadsPerThreadgroup(
                        MTLSize {
                            width: a[0],
                            height: a[1],
                            depth: a[2],
                        },
                        size,
                    );
                }
                e.endEncoding();
            }
            VIEWPORT => {
                self.area = [a[2] as f32, a[3] as f32];
                self.encoder()?.setViewport(MTLViewport {
                    originX: a[0] as f64,
                    originY: a[1] as f64,
                    width: a[2] as f64,
                    height: a[3] as f64,
                    znear: 0.,
                    zfar: 1.,
                })
            }
            SCISSOR | RESET_SCISSOR => {
                let (x, y, width, height) = if op == RESET_SCISSOR {
                    (0, 0, self.w, self.h)
                } else {
                    (a[0], a[1], a[2], a[3])
                };
                if x + width > self.w || y + height > self.h {
                    return Err("Invalid scissor".into());
                }
                {
                    self.encoder()?.setScissorRect(MTLScissorRect {
                        x,
                        y,
                        width,
                        height,
                    })
                }
            }
            BIND_PIPELINE => {
                self.groups = self.pipelines.get(&a[0]).ok_or("Pipeline released")?.2;
                let (p, d, _) = &self.pipelines[&a[0]];
                let e = self.encoder()?;
                e.setRenderPipelineState(p);
                e.setDepthStencilState(Some(d));
                e.setCullMode(if a[1] != 0 {
                    MTLCullMode::Back
                } else {
                    MTLCullMode::None
                });
                e.setDepthBias_slopeScale_clamp(f(2), f(3), 0.);
            }
            BIND_BUFFER => {
                let e = self.encoder()?;
                if a[0] >= 31 {
                    return Err("Buffer index".into());
                }
                // Inline small constants into Metal command memory instead of
                // allocating a separate GPU buffer for every section uniform.
                if a[1] == 1 && (1..=4096).contains(&len) {
                    unsafe {
                        e.setVertexBytes_length_atIndex(ptr()?, len, a[0]);
                        if self.meshes {
                            e.setMeshBytes_length_atIndex(ptr()?, len, a[0]);
                        }
                        e.setFragmentBytes_length_atIndex(ptr()?, len, a[0]);
                    }
                    return Ok(0);
                }
                let (b, offset) = if a[1] <= 1 { stream()? } else { (buffer()?, 0) };
                unsafe {
                    match a[1] {
                        0 => {
                            e.setVertexBuffer_offset_atIndex(Some(&b), offset, a[0]);
                            if self.meshes {
                                e.setMeshBuffer_offset_atIndex(Some(&b), offset, a[0]);
                            }
                        }
                        1 => {
                            e.setVertexBuffer_offset_atIndex(Some(&b), offset, a[0]);
                            if self.meshes {
                                e.setMeshBuffer_offset_atIndex(Some(&b), offset, a[0]);
                            }
                            e.setFragmentBuffer_offset_atIndex(Some(&b), offset, a[0]);
                        }
                        format => {
                            let stride = texel_size(format)?;
                            if len == 0 || len % stride != 0 {
                                return Err(format!("Invalid texel length {len} for {format}"));
                            }
                            // The descriptor spans exactly the bytes copied into the shared buffer.
                            let d=MTLTextureDescriptor::textureBufferDescriptorWithPixelFormat_width_resourceOptions_usage(MTLPixelFormat(format),len/stride,MTLResourceOptions::StorageModeShared,MTLTextureUsage::ShaderRead);
                            let tex = b
                                .newTextureWithDescriptor_offset_bytesPerRow(&d, 0, len)
                                .ok_or("Metal texel buffer view")?;
                            e.setVertexTexture_atIndex(Some(&tex), a[0]);
                            if self.meshes {
                                e.setMeshTexture_atIndex(Some(&tex), a[0]);
                            }
                            e.setFragmentTexture_atIndex(Some(&tex), a[0]);
                            let id = self.alloc();
                            self.textures.insert(id, tex);
                            return Ok(id);
                        }
                    }
                }
            }
            BUFFER => {
                if len == 0 || !len.is_multiple_of(4) {
                    return Err("Stored buffer size".into());
                }
                let gpu = buffer()?;
                let id = self.alloc();
                self.buffers.insert(
                    id,
                    Stored {
                        gpu,
                        views: HashMap::new(),
                    },
                );
                return Ok(id);
            }
            MEMORY => {
                if self.enc.is_some() || self.compute.is_some() {
                    return Err("New memory inside another pass".into());
                }
                if a[0] == 0 || a[0] > self.device.maxBufferLength() {
                    return Err(format!("{} bytes of memory in one piece", a[0]));
                }
                let gpu = self
                    .device
                    .newBufferWithLength_options(
                        a[0],
                        if a[1] == 1 {
                            MTLResourceOptions::StorageModeShared
                        } else {
                            MTLResourceOptions::StorageModePrivate
                        },
                    )
                    .ok_or_else(|| format!("{} bytes of memory", a[0]))?;
                let cmd = self.command()?;
                let blit = cmd.blitCommandEncoder().ok_or("Memory encoder")?;
                blit.fillBuffer_range_value(&gpu, NSRange::new(0, a[0]), 0);
                blit.endEncoding();
                let id = self.alloc();
                self.buffers.insert(
                    id,
                    Stored {
                        gpu,
                        views: HashMap::new(),
                    },
                );
                return Ok(id);
            }
            PEEK => {
                let gpu = &self.buffers.get(&a[0]).ok_or("Memory released")?.gpu;
                if gpu.storageMode() != MTLStorageMode::Shared
                    || a[1] % 4 != 0
                    || a[1] + 4 > gpu.length()
                {
                    return Err("Memory out of sight".into());
                }
                // The GPU may write this very moment, but four bytes change all at once.
                let seen = unsafe { gpu.contents().cast::<u32>().add(a[1] / 4).read_volatile() };
                return Ok(seen as usize);
            }
            BIND_MEMORY => {
                let gpu = &self.buffers.get(&a[0]).ok_or("Memory released")?.gpu;
                // The game's own buffers start above these.
                if a[1] >= 16 {
                    return Err(format!("Memory slot {}", a[1]));
                }
                unsafe {
                    if let Some((e, _)) = &self.compute {
                        e.setBuffer_offset_atIndex(Some(gpu), 0, a[1]);
                    } else {
                        let e = self.encoder()?;
                        e.setVertexBuffer_offset_atIndex(Some(gpu), 0, a[1]);
                        if self.meshes {
                            e.setMeshBuffer_offset_atIndex(Some(gpu), 0, a[1]);
                        }
                        e.setFragmentBuffer_offset_atIndex(Some(gpu), 0, a[1]);
                    }
                }
            }
            WRITE_BUFFER => {
                if self.enc.is_some() {
                    return Err("Buffer write inside render pass".into());
                }
                let gpu = self
                    .buffers
                    .get(&a[0])
                    .ok_or("Stored buffer released")?
                    .gpu
                    .clone();
                // macOS blits need four-byte offsets and sizes.
                if a[1].checked_add(len).is_none_or(|end| end > gpu.length())
                    || !a[1].is_multiple_of(4)
                    || !len.is_multiple_of(4)
                {
                    return Err(format!("Invalid buffer write {} {len}", a[1]));
                }
                if len == 0 {
                    return Ok(0);
                }
                let cmd = self.command()?;
                let (staging, offset) = self.stage(ptr()?, len)?;
                let blit = cmd.blitCommandEncoder().ok_or("Buffer write encoder")?;
                // Both ranges were bounds-checked above.
                unsafe {
                    blit.copyFromBuffer_sourceOffset_toBuffer_destinationOffset_size(
                        &staging, offset, &gpu, a[1], len,
                    );
                }
                blit.endEncoding();
            }
            BIND_STORED => {
                let gpu = &self.buffers.get(&a[0]).ok_or("Stored buffer released")?.gpu;
                if a[1] >= gpu.length() || a[2] >= 31 {
                    return Err(format!("Invalid buffer range {a:?}"));
                }
                let e = self.encoder()?;
                unsafe {
                    e.setVertexBuffer_offset_atIndex(Some(gpu), a[1], a[2]);
                    if self.meshes {
                        e.setMeshBuffer_offset_atIndex(Some(gpu), a[1], a[2]);
                    }
                }
            }
            BIND_TEXELS => {
                let (id, slot, format, offset, size) = (a[0], a[1], a[2], a[3], a[4]);
                let stride = texel_size(format)?;
                let stored = self.buffers.get_mut(&id).ok_or("Stored buffer released")?;
                if slot >= 31
                    || size == 0
                    || !size.is_multiple_of(stride)
                    || offset
                        .checked_add(size)
                        .is_none_or(|end| end > stored.gpu.length())
                {
                    return Err(format!("Invalid texel range {a:?}"));
                }
                let key = (offset, size, format);
                if !stored.views.contains_key(&key) {
                    // The view spans exactly the range checked above.
                    let view = unsafe {
                        let d = MTLTextureDescriptor::textureBufferDescriptorWithPixelFormat_width_resourceOptions_usage(MTLPixelFormat(format), size / stride, MTLResourceOptions::StorageModeShared, MTLTextureUsage::ShaderRead);
                        stored
                            .gpu
                            .newTextureWithDescriptor_offset_bytesPerRow(&d, offset, size)
                    }
                    .ok_or("Metal texel buffer view")?;
                    stored.views.insert(key, view);
                }
                let view = &self.buffers[&id].views[&key];
                let e = self.encoder()?;
                unsafe {
                    e.setVertexTexture_atIndex(Some(view), slot);
                    if self.meshes {
                        e.setMeshTexture_atIndex(Some(view), slot);
                    }
                    e.setFragmentTexture_atIndex(Some(view), slot);
                }
            }
            DRAW_STORED => {
                let gpu = &self
                    .buffers
                    .get(&a[7])
                    .ok_or("Stored index buffer released")?
                    .gpu;
                if !matches!(a[6], 2 | 4)
                    || a[3]
                        .checked_add(a[1])
                        .and_then(|end| end.checked_mul(a[6]))
                        .is_none_or(|end| end > gpu.length())
                {
                    return Err("Index buffer overrun".into());
                }
                if self.groups.is_some() {
                    let order = Some((&**gpu, 0, a[6]));
                    return self.draw_mesh(a[0], order, [a[3], a[1], a[2], a[4], a[5]]);
                }
                // The index range was checked against the whole buffer above.
                unsafe {
                    self.encoder()?.drawIndexedPrimitives_indexCount_indexType_indexBuffer_indexBufferOffset_instanceCount_baseVertex_baseInstance(MTLPrimitiveType(a[0]),a[1],MTLIndexType((a[6]/2)-1),gpu,a[3]*a[6],a[2],a[4] as isize,a[5])
                }
            }
            // Three numbers per draw: the first index or vertex, how many, and the base vertex.
            DRAW_MANY => {
                let (mode, instances, start, width) = (MTLPrimitiveType(a[0]), a[1], a[2], a[3]);
                if len % 12 != 0 {
                    return Err("Draw list size".into());
                }
                // The length was checked, and Java hands over a direct buffer that outlives the call.
                let list = unsafe {
                    std::slice::from_raw_parts(ptr()?.cast::<[i32; 3]>().as_ptr(), len / 12)
                };
                let gpu = match width {
                    0 => None,
                    2 | 4 => Some(
                        &self
                            .buffers
                            .get(&a[4])
                            .ok_or("Stored index buffer released")?
                            .gpu,
                    ),
                    _ => return Err("Index size".into()),
                };
                let e = self.encoder()?;
                for &[first, count, base] in list {
                    let (Ok(first), Ok(count)) = (usize::try_from(first), usize::try_from(count))
                    else {
                        return Err(format!("Invalid draw {first} {count}"));
                    };
                    if count == 0 {
                        continue;
                    }
                    if self.groups.is_some() {
                        if gpu.is_some_and(|gpu| (first + count) * width > gpu.length()) {
                            return Err("Index buffer overrun".into());
                        }
                        let order = gpu.map(|gpu| (&**gpu, 0, width));
                        let base = base as usize;
                        self.draw_mesh(mode.0, order, [first, count, instances, base, start])?;
                        continue;
                    }
                    let Some(gpu) = gpu else {
                        unsafe {
                            e.drawPrimitives_vertexStart_vertexCount_instanceCount_baseInstance(
                                mode, first, count, instances, start,
                            )
                        }
                        continue;
                    };
                    if (first + count) * width > gpu.length() {
                        return Err("Index buffer overrun".into());
                    }
                    // The index range was checked against the whole buffer above.
                    unsafe {
                        e.drawIndexedPrimitives_indexCount_indexType_indexBuffer_indexBufferOffset_instanceCount_baseVertex_baseInstance(mode, count, MTLIndexType(width / 2 - 1), gpu, first * width, instances, base as isize, start)
                    }
                }
            }
            BIND_TEXTURE => {
                let e = self.encoder()?;
                let t = self.texture(a[1])?;
                let sampler = self.samplers.get(&a[2]);
                // Subpass inputs and what shaders write have no sampler and may use any slot.
                if a[0] >= if a[2] == 0 { TEXTURES } else { 16 } {
                    return Err("Texture slot".into());
                }
                unsafe {
                    e.setVertexTexture_atIndex(Some(t), a[0]);
                    if self.meshes {
                        e.setMeshTexture_atIndex(Some(t), a[0]);
                    }
                    e.setFragmentTexture_atIndex(Some(t), a[0]);
                    if a[2] != 0 {
                        let s = sampler.ok_or("Sampler released")?;
                        e.setVertexSamplerState_atIndex(Some(s), a[0]);
                        if self.meshes {
                            e.setMeshSamplerState_atIndex(Some(s), a[0]);
                        }
                        e.setFragmentSamplerState_atIndex(Some(s), a[0]);
                    }
                }
            }
            DRAW => {
                if self.groups.is_some() {
                    if a[6] != 0 && (a[1] + a[3]) * a[6] > len {
                        return Err("Index buffer overrun".into());
                    }
                    let stream = if a[6] == 0 { None } else { Some(stream()?) };
                    let order = stream.as_ref().map(|(b, offset)| (&**b, *offset, a[6]));
                    return self.draw_mesh(a[0], order, [a[3], a[1], a[2], a[4], a[5]]);
                }
                let e = self.encoder()?;
                let mode = MTLPrimitiveType(a[0]);
                if a[6] == 0 {
                    unsafe {
                        e.drawPrimitives_vertexStart_vertexCount_instanceCount_baseInstance(
                            mode, a[3], a[1], a[2], a[5],
                        )
                    }
                } else {
                    if (a[1] + a[3]) * a[6] > len {
                        return Err("Index buffer overrun".into());
                    }
                    let (b, offset) = stream()?;
                    unsafe {
                        e.drawIndexedPrimitives_indexCount_indexType_indexBuffer_indexBufferOffset_instanceCount_baseVertex_baseInstance(mode,a[1],MTLIndexType((a[6]/2)-1),&b,offset+a[3]*a[6],a[2],a[4] as isize,a[5])
                    }
                }
            }
            _ => return Err(format!("Unknown Metal op {op}")),
        }
        Ok(0)
    }
}
thread_local! {static GAME:RefCell<Option<Game>>=const{RefCell::new(None)};}
#[unsafe(no_mangle)]
extern "system" fn Java_dev_pearl_Metal_command(
    mut env: JNIEnv,
    _class: JClass,
    op: i32,
    data: JByteBuffer,
    args: JLongArray,
) -> i64 {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        autoreleasepool(|_| {
            GAME.with_borrow_mut(|g| -> Result<usize> {
                if op == INIT {
                    *g = Some(Game::new()?);
                    return Ok(0);
                }
                if op == SHUTDOWN {
                    if let Some(mut game) = g.take() {
                        game.drain()?;
                        let t = game.timeline;
                        eprintln!("Pearl frames={} submitted={} completed={} peak_slots={} blocking_waits={}",t.frame,t.submitted,t.completed,t.peak,t.stalls);
                    }
                    return Ok(0);
                }
                if op == REHEARSE && g.is_none() {
                    *g = Some(Game::helper()?);
                }
                let mut a = [0i64; 12];
                let n = env.get_array_length(&args).map_err(|e| e.to_string())? as usize;
                if ARITY.get(op as usize) != Some(&n) {
                    return Err("JNI Metal command arity mismatch".into());
                }
                env.get_long_array_region(&args, 0, &mut a[..n])
                    .map_err(|e| e.to_string())?;
                let (ptr, len) = if data.is_null() {
                    (None, 0)
                } else {
                    (
                        NonNull::new(
                            env.get_direct_buffer_address(&data)
                                .map_err(|e| e.to_string())?
                                .cast(),
                        ),
                        env.get_direct_buffer_capacity(&data)
                            .map_err(|e| e.to_string())?,
                    )
                };
                g.as_mut().ok_or("Metal call outside device thread")?.run(
                    op,
                    &a.map(|x| x as usize)[..n],
                    ptr,
                    len,
                )
            })
        })
    }))
    .unwrap_or_else(|_| Err("Metal command panic".into()));
    match result {
        Ok(x) => x as i64,
        Err(e) => {
            let _ = env.throw_new(
                "java/lang/IllegalStateException",
                format!("Metal op {op}: {e}"),
            );
            0
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn errors_come_before_warnings() {
        let all = "Compilation failed:\n\nprogram_source:2:3: warning: unused\n  int a;\n  ^\nprogram_source:9:1: error: no b\n  b;\n  ^\nmore";
        assert_eq!(
            error_first(all),
            format!("program_source:9:1: error: no b\n  b;\n  ^\n{all}")
        );
        assert_eq!(error_first("no memory"), "no memory");
    }
    #[test]
    fn frame_slots_wait_before_reuse() {
        autoreleasepool(|_| {
            let mut game = Game::new().unwrap();
            for frame in 0usize..12 {
                game.timeline.begin().unwrap();
                assert!(game.timeline.completed >= frame.saturating_sub(FRAMES - 1));
                game.command().unwrap();
                let (buf, offset) = game.uploads.reserve(frame, 17).unwrap();
                assert_eq!(offset, 0);
                assert!(std::ptr::eq(buf, &*game.uploads.buffers[frame % FRAMES]));
                assert_eq!(game.uploads.reserve(frame, 1).unwrap().1, 256);
                assert!(game.uploads.reserve(frame, UPLOAD_CAPACITY).is_none());
                game.uploads.cursor.set(0);
                game.flush().unwrap();
                game.timeline.presented();
                assert!(game.timeline.peak <= FRAMES);
            }
            game.drain().unwrap();
            assert_eq!(game.timeline.completed, 12);
            assert!(game.timeline.pending.is_empty());
        });
    }

    #[test]
    fn staged_rows_survive_source_reuse_and_texture_release() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let texture = g.run(TEXTURE, &[70, 3, 2, 1, 1, 4], None, 0).unwrap();
            let view = g.run(VIEW, &[texture, 0, 1, 1], None, 0).unwrap();
            let mut input = [0u8; 28];
            input[..12].fill(41);
            input[16..].fill(87);
            let addr = NonNull::new(input.as_mut_ptr().cast());
            g.run(
                UPLOAD,
                &[texture, 0, 0, 0, 0, 3, 2, 4, 4],
                addr,
                input.len(),
            )
            .unwrap();
            input.fill(0);
            let serial = g.run(FENCE, &[], None, 0).unwrap();
            assert_eq!(serial, 1);
            g.run(RELEASE, &[texture], None, 0).unwrap();
            assert_eq!(g.run(WAIT, &[serial], None, 0).unwrap(), 1);
            assert_eq!(g.run(POLL, &[serial], None, 0).unwrap(), 1);
            g.run(READBACK, &[view, 0, 0, 0, 3, 2, 4], addr, input.len())
                .unwrap();
            assert_eq!(input[..12], [41; 12]);
            assert_eq!(input[12..24], [87; 12]);
        });
    }

    #[test]
    fn mip_levels_average_the_level_above() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let texture = g.run(TEXTURE, &[70, 4, 2, 1, 3, 4], None, 0).unwrap();
            // The left half averages 60, the right half 200.
            let mut input = [40u8, 80, 200, 200, 40, 80, 200, 200].map(|v| [v; 4]);
            let (ptr, len) = bytes(&mut input);
            g.run(UPLOAD, &[texture, 0, 0, 0, 0, 4, 2, 4, 4], ptr, len)
                .unwrap();
            g.run(MIPMAPS, &[texture], None, 0).unwrap();
            for (level, expected) in [(1, vec![60u8, 200]), (2, vec![130])] {
                let mut pixels = vec![[0u8; 4]; expected.len()];
                let (ptr, len) = bytes(&mut pixels);
                g.run(
                    READBACK,
                    &[texture, level, 0, 0, expected.len(), 1, 4],
                    ptr,
                    len,
                )
                .unwrap();
                for (pixel, value) in pixels.iter().zip(expected) {
                    assert!(pixel.iter().all(|c| c.abs_diff(value) < 2), "{pixels:?}");
                }
            }
            let flat = g.run(TEXTURE, &[70, 4, 2, 1, 1, 4], None, 0).unwrap();
            assert!(g.run(MIPMAPS, &[flat], None, 0).is_err());
        });
    }

    #[test]
    fn compute_reads_a_volume_and_writes_a_texture() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let volume = g
                .run(TEXTURE, &[10, 2, 2, 4, 1, 4 | VOLUME], None, 0)
                .unwrap();
            for layer in 0..4 {
                let mut texels = [layer as u8 * 60; 4];
                let (ptr, len) = bytes(&mut texels);
                g.run(UPLOAD, &[volume, 0, layer, 0, 0, 2, 2, 2, 1], ptr, len)
                    .unwrap();
            }
            let mut texels = [0u8; 4];
            let (ptr, len) = bytes(&mut texels);
            assert!(
                g.run(UPLOAD, &[volume, 0, 4, 0, 0, 2, 2, 2, 1], ptr, len)
                    .is_err()
            );
            assert!(
                g.run(TEXTURE, &[70, 4096, 2, 2, 1, VOLUME], None, 0)
                    .is_err()
            );
            let smooth = g.run(SAMPLER, &[0, 0, 1, 1, 0, 0], None, 0).unwrap();
            let out = g
                .run(TEXTURE, &[70, 4, 1, 1, 1, SHADER_WRITE], None, 0)
                .unwrap();
            let plain = g.run(TEXTURE, &[70, 4, 1, 1, 1, 4], None, 0).unwrap();
            let mut source = *b"#include <metal_stdlib>
using namespace metal;
kernel void f(uint3 at [[thread_position_in_grid]], constant float4& add [[buffer(16)]],
    texture3d<float> v [[texture(0)]], sampler s [[sampler(0)]],
    texture2d<float, access::write> o [[texture(1)]]) {
  float z = v.sample(s, float3(0.5, 0.5, (float(at.x) + 1.0) / 4.0)).r;
  o.write(float4(z, 0, 0, 0) + add, uint2(at.x, 0));
}";
            let (ptr, len) = bytes(&mut source);
            assert!(g.run(COMPUTE, &[0, 1, 1, 0], ptr, len).is_err());
            let (ptr, len) = bytes(&mut source);
            let program = g.run(COMPUTE, &[2, 1, 1, 0], ptr, len).unwrap();
            let mut add = [0f32, 0.2, 0.0, 1.0];
            let (ptr, len) = bytes(&mut add);
            g.run(BEGIN_COMPUTE, &[program], ptr, len).unwrap();
            assert!(g.run(SUBMIT, &[], None, 0).is_err());
            g.run(COMPUTE_TEXTURE, &[0, volume, smooth], None, 0)
                .unwrap();
            // Only the slots that shaders write to need a texture that allows it.
            for slot in [WRITTEN.start, WRITTEN.end - 1] {
                assert!(g.run(COMPUTE_TEXTURE, &[slot, plain, 0], None, 0).is_err());
            }
            for slot in [WRITTEN.start - 1, WRITTEN.end] {
                g.run(COMPUTE_TEXTURE, &[slot, plain, 0], None, 0).unwrap();
            }
            g.run(COMPUTE_TEXTURE, &[1, out, 0], None, 0).unwrap();
            g.run(DISPATCH, &[2, 1, 1], None, 0).unwrap();
            assert!(g.run(DISPATCH, &[1, 1, 1], None, 0).is_err());
            let mut pixels = [[0u8; 4]; 4];
            let (ptr, len) = bytes(&mut pixels);
            g.run(READBACK, &[out, 0, 0, 0, 4, 1, 4], ptr, len).unwrap();
            // Halfway between two layers, and between the last and the first at the end.
            for (pixel, red) in pixels.iter().zip([30u8, 90, 150, 90]) {
                assert!(pixel[0].abs_diff(red) < 2, "{pixels:?}");
                assert_eq!((pixel[1], pixel[3]), (51, 255));
            }
        });
    }

    // Packs note blocks in a volume while they draw shadows, from the shader for the corners, and
    // count on finding it empty again in the next frame.
    #[test]
    fn corners_write_a_volume_and_a_wipe_empties_it() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            // Whole numbers of 16 bits.
            let volume = g
                .run(TEXTURE, &[23, 4, 2, 3, 1, VOLUME | SHADER_WRITE], None, 0)
                .unwrap();
            let target = g.run(TEXTURE, &[70, 4, 4, 1, 1, 4], None, 0).unwrap();
            let out = g
                .run(TEXTURE, &[70, 24, 1, 1, 1, SHADER_WRITE], None, 0)
                .unwrap();
            let mut source = *b"#include <metal_stdlib>
using namespace metal;
struct V { float4 at [[position]]; };
vertex V main0(uint i [[vertex_id]],
    texture3d<ushort, access::write> o [[texture(40)]]) {
  o.write(ushort4(i + 1, 0, 0, 0), uint3(i % 4, i / 4 % 2, i / 8));
  return { float4(9, 9, 0, 1) };
}";
            let (ptr, len) = bytes(&mut source);
            g.run(SHADER, &[0], ptr, len).unwrap();
            let mut source = *b"#include <metal_stdlib>
using namespace metal;
fragment float4 main0() { return 1; }";
            let (ptr, len) = bytes(&mut source);
            g.run(SHADER, &[1], ptr, len).unwrap();
            g.run(COLOR_TARGET, &[0, 15], None, 0).unwrap();
            let mut read = *b"#include <metal_stdlib>
using namespace metal;
kernel void f(uint at [[thread_position_in_grid]], texture3d<ushort> v [[texture(0)]],
    sampler s [[sampler(0)]], texture2d<float, access::write> o [[texture(40)]]) {
  ushort n = v.read(uint3(at % 4, at / 4 % 2, at / 8)).r;
  o.write(float4(n / 255.0, 0, 0, 1), uint2(at, 0));
}";
            let (ptr, len) = bytes(&mut read);
            let program = g.run(COMPUTE, &[24, 1, 1, 0], ptr, len).unwrap();
            let sharp = g.run(SAMPLER, &[1, 1, 0, 0, 0, 0], None, 0).unwrap();
            let look = |g: &mut Game| {
                let mut none = [0f32; 4];
                let (ptr, len) = bytes(&mut none);
                g.run(BEGIN_COMPUTE, &[program], ptr, len).unwrap();
                g.run(COMPUTE_TEXTURE, &[0, volume, sharp], None, 0).unwrap();
                g.run(COMPUTE_TEXTURE, &[40, out, 0], None, 0).unwrap();
                g.run(DISPATCH, &[1, 1, 1], None, 0).unwrap();
                let mut pixels = [[0u8; 4]; 24];
                let (ptr, len) = bytes(&mut pixels);
                g.run(READBACK, &[out, 0, 0, 0, 24, 1, 4], ptr, len).unwrap();
                pixels.map(|p| p[0])
            };
            g.run(WIPE, &[volume], None, 0).unwrap();
            assert_eq!(look(&mut g), [0; 24]);
            let args = [target, 2, 1, 0, 0, 0, 0, 0, 0, 0];
            g.run(ATTACHMENT, &args, None, 0).unwrap();
            g.run(BEGIN_PASS, &[], None, 0).unwrap();
            assert!(g.run(WIPE, &[volume], None, 0).is_err());
            let pipeline = g.run(PIPELINE, &[7, 0], None, 0).unwrap();
            g.run(BIND_PIPELINE, &[pipeline, 0, 0, 0], None, 0).unwrap();
            assert!(g.run(BIND_TEXTURE, &[TEXTURES, volume, 0], None, 0).is_err());
            g.run(BIND_TEXTURE, &[40, volume, 0], None, 0).unwrap();
            g.run(DRAW, &[3, 24, 1, 0, 0, 0, 0], None, 0).unwrap();
            g.run(END_PASS, &[], None, 0).unwrap();
            assert_eq!(look(&mut g), std::array::from_fn(|i| i as u8 + 1));
            g.run(WIPE, &[volume], None, 0).unwrap();
            assert_eq!(look(&mut g), [0; 24]);
        });
    }

    // Eight runs in one group leave numbers for each other in 64 KiB, twice what a group can share.
    #[test]
    fn compute_shares_a_buffer() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let out = g
                .run(TEXTURE, &[70, 8, 1, 1, 1, SHADER_WRITE], None, 0)
                .unwrap();
            let mut source = *b"#include <metal_stdlib>
using namespace metal;
kernel void f(uint at [[thread_index_in_threadgroup]], constant float4& unit [[buffer(16)]],
    device float* shared [[buffer(17)]], texture2d<float, access::write> o [[texture(0)]]) {
  shared[at * 2048] = float(at) * unit.x;
  threadgroup_barrier(mem_flags::mem_device);
  o.write(float4(shared[(7 - at) * 2048], 0, 0, 1), uint2(at, 0));
}";
            let (ptr, len) = bytes(&mut source);
            assert!(g.run(COMPUTE, &[8, 1, 1, usize::MAX], ptr, len).is_err());
            let (ptr, len) = bytes(&mut source);
            let program = g.run(COMPUTE, &[8, 1, 1, 65536], ptr, len).unwrap();
            let mut unit = [20f32 / 255.0, 0.0, 0.0, 0.0];
            let (ptr, len) = bytes(&mut unit);
            g.run(BEGIN_COMPUTE, &[program], ptr, len).unwrap();
            g.run(COMPUTE_TEXTURE, &[0, out, 0], None, 0).unwrap();
            g.run(DISPATCH, &[1, 1, 1], None, 0).unwrap();
            let mut pixels = [[0u8; 4]; 8];
            let (ptr, len) = bytes(&mut pixels);
            g.run(READBACK, &[out, 0, 0, 0, 8, 1, 4], ptr, len).unwrap();
            for (at, pixel) in pixels.iter().enumerate() {
                assert!(pixel[0].abs_diff((7 - at as u8) * 20) < 2, "{pixels:?}");
            }
        });
    }
    #[test]
    fn compute_counts_in_a_texture_and_keeps_memory() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let out = g
                .run(TEXTURE, &[53, 2, 1, 1, 1, SHADER_WRITE], None, 0)
                .unwrap();
            let kept = g.run(MEMORY, &[16, 0], None, 0).unwrap();
            let seen = g.run(MEMORY, &[16, 1], None, 0).unwrap();
            let mut source = *b"#include <metal_stdlib>
using namespace metal;
kernel void f(uint at [[thread_index_in_threadgroup]], device atomic_uint* kept [[buffer(3)]],
    device atomic_uint* seen [[buffer(4)]], texture2d<uint, access::read_write> o [[texture(0)]]) {
  atomic_fetch_add_explicit(seen + 1, 1, memory_order_relaxed);
  o.atomic_fetch_add(uint2(at & 1, 0), uint4(1));
  uint before = atomic_fetch_add_explicit(kept + 1, 1, memory_order_relaxed);
  if (before == 8) o.atomic_fetch_add(uint2(1, 0), uint4(1000));
}";
            let (ptr, len) = bytes(&mut source);
            let program = g.run(COMPUTE, &[8, 1, 1, 0], ptr, len).unwrap();
            for _ in 0..2 {
                let mut values = [0f32; 4];
                let (ptr, len) = bytes(&mut values);
                g.run(BEGIN_COMPUTE, &[program], ptr, len).unwrap();
                g.run(COMPUTE_TEXTURE, &[0, out, 0], None, 0).unwrap();
                g.run(BIND_MEMORY, &[kept, 3], None, 0).unwrap();
                g.run(BIND_MEMORY, &[seen, 4], None, 0).unwrap();
                g.run(DISPATCH, &[1, 1, 1], None, 0).unwrap();
            }
            let mut counts = [0u32; 2];
            let (ptr, len) = bytes(&mut counts);
            g.run(READBACK, &[out, 0, 0, 0, 2, 1, 4], ptr, len).unwrap();
            // The second run finds what the first one left in the memory.
            assert_eq!(counts, [8, 1008]);
            assert_eq!(g.run(PEEK, &[seen, 4], None, 0).unwrap(), 16);
            assert!(g.run(PEEK, &[seen, 16], None, 0).is_err());
            // Private memory has no address the processor could read.
            assert!(g.run(PEEK, &[kept, 0], None, 0).is_err());
        });
    }
    // Shader packs overflow 16-bit buffers and look for what is no number afterwards.
    #[test]
    fn shaders_notice_what_is_no_number() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let out = g
                .run(TEXTURE, &[70, 1, 1, 1, 1, SHADER_WRITE], None, 0)
                .unwrap();
            let mut source = *b"#include <metal_stdlib>
using namespace metal;
kernel void f(constant float4& unit [[buffer(16)]],
    texture2d<float, access::write> o [[texture(0)]]) {
  float endless = unit.x / unit.y;
  float none = endless * unit.y;
  o.write(float4(isinf(endless), isnan(none), none == none, 1), uint2(0, 0));
}";
            let (ptr, len) = bytes(&mut source);
            let program = g.run(COMPUTE, &[1, 1, 1, 0], ptr, len).unwrap();
            let mut unit = [1f32, 0.0, 0.0, 0.0];
            let (ptr, len) = bytes(&mut unit);
            g.run(BEGIN_COMPUTE, &[program], ptr, len).unwrap();
            g.run(COMPUTE_TEXTURE, &[0, out, 0], None, 0).unwrap();
            g.run(DISPATCH, &[1, 1, 1], None, 0).unwrap();
            let mut pixel = [0u8; 4];
            let (ptr, len) = bytes(&mut pixel);
            g.run(READBACK, &[out, 0, 0, 0, 1, 1, 4], ptr, len).unwrap();
            assert_eq!(pixel, [255, 255, 0, 255]);
        });
    }
    fn bytes<T>(data: &mut [T]) -> (Option<NonNull<c_void>>, usize) {
        let len = std::mem::size_of_val(data);
        (NonNull::new(data.as_mut_ptr().cast()), len)
    }

    // Draws the first texel and the first index of stored buffers around writes
    // recorded in the same submission. Each draw must see only earlier writes.
    #[test]
    fn stored_buffer_writes_are_ordered_between_draws() {
        const VERTEX: &str = "#include <metal_stdlib>
using namespace metal;
vertex float4 v(uint i [[vertex_id]]) {
    // Index 9 is off screen, so a stale index buffer draws nothing.
    return i > 2 ? float4(9, 9, 0, 1) : float4(i == 1 ? 3 : -1, i == 2 ? 3 : -1, 0, 1);
}";
        const FRAGMENT: &str = "#include <metal_stdlib>
using namespace metal;
fragment float4 f(texture_buffer<uint> t [[texture(3)]]) {
    return float4(t.read(1u)) / 255.0;
}";
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            // Two RGBA32Uint texels. The shader reads the second.
            let mut texels = [0u32; 8];
            texels[4..].fill(10);
            let (ptr, len) = bytes(&mut texels);
            let buffer = g.run(BUFFER, &[], ptr, len).unwrap();
            let mut indices = [0u16, 1, 2, 9];
            let (ptr, len) = bytes(&mut indices);
            let index = g.run(BUFFER, &[], ptr, len).unwrap();
            let mut pipeline = 0;
            let mut targets = Vec::new();
            for value in [10u32, 20, 30] {
                if value != 10 {
                    let mut update = [value; 4];
                    let (ptr, len) = bytes(&mut update);
                    g.run(WRITE_BUFFER, &[buffer, 16], ptr, len).unwrap();
                }
                let target = g.run(TEXTURE, &[70, 1, 1, 1, 1, 0], None, 0).unwrap();
                g.run(ATTACHMENT, &[target, 2, 1, 0, 0, 0, 0, 0, 0, 0], None, 0)
                    .unwrap();
                g.run(BEGIN_PASS, &[], None, 0).unwrap();
                if pipeline == 0 {
                    for (stage, source) in [VERTEX, FRAGMENT].into_iter().enumerate() {
                        let mut source = source.as_bytes().to_vec();
                        let (ptr, len) = bytes(&mut source);
                        g.run(SHADER, &[stage], ptr, len).unwrap();
                    }
                    pipeline = g.run(PIPELINE, &[7, 0], None, 0).unwrap();
                }
                g.run(BIND_PIPELINE, &[pipeline, 0, 0, 0], None, 0).unwrap();
                g.run(BIND_TEXELS, &[buffer, 3, 123, 0, 32], None, 0)
                    .unwrap();
                g.run(DRAW_STORED, &[3, 3, 1, 0, 0, 0, 2, index], None, 0)
                    .unwrap();
                assert!(
                    g.run(DRAW_STORED, &[3, 3, 1, 2, 0, 0, 2, index], None, 0)
                        .is_err()
                );
                assert!(g.run(WRITE_BUFFER, &[buffer, 0], None, 0).is_err());
                g.run(END_PASS, &[], None, 0).unwrap();
                targets.push((target, value as u8));
            }
            // Clear the first index afterwards. Earlier draws must not notice.
            let mut hidden = [9u16, 9];
            let (ptr, len) = bytes(&mut hidden);
            g.run(WRITE_BUFFER, &[index, 0], ptr, len).unwrap();
            assert_eq!(g.buffers[&buffer].views.len(), 1);
            assert_eq!(g.timeline.submitted, 0);
            // Closing the Java buffers must not disturb recorded work.
            g.run(RELEASE, &[buffer], None, 0).unwrap();
            g.run(RELEASE, &[index], None, 0).unwrap();
            assert!(g.buffers.is_empty());
            for (target, value) in targets {
                let mut pixel = [0u8; 4];
                let (ptr, len) = bytes(&mut pixel);
                g.run(READBACK, &[target, 0, 0, 0, 1, 1, 4], ptr, len)
                    .unwrap();
                assert_eq!(pixel, [value; 4]);
            }
        });
    }

    #[test]
    fn stored_buffer_writes_are_bounds_checked() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let mut data = [0u8; 16];
            let (ptr, len) = bytes(&mut data);
            assert!(g.run(BUFFER, &[], ptr, 6).is_err());
            let id = g.run(BUFFER, &[], ptr, len).unwrap();
            for (offset, size) in [(4, 16), (2, 4), (0, 6), (usize::MAX - 3, 4)] {
                assert!(g.run(WRITE_BUFFER, &[id, offset], ptr, size).is_err());
            }
            g.run(WRITE_BUFFER, &[id, 12], ptr, 4).unwrap();
            g.run(RELEASE, &[id], None, 0).unwrap();
            assert!(g.run(WRITE_BUFFER, &[id, 0], ptr, 4).is_err());
            g.drain().unwrap();
        });
    }

    // Two colors, one of them whole numbers, and depth. Only the named area may change.
    #[test]
    fn helpers_compile_without_a_pass() {
        autoreleasepool(|_| {
            let mut g = Game::helper().unwrap();
            for _ in 0..2 {
                g.run(REHEARSE, &[70, 0, 0, 0, 0, 0, 0, 0, 252], None, 0)
                    .unwrap();
                for (stage, source) in [
                    "vertex float4 v(uint i [[vertex_id]]) { return float4(i); }",
                    "fragment float4 f() { return float4(1); }",
                ]
                .into_iter()
                .enumerate()
                {
                    let mut source = format!("using namespace metal;\n{source}").into_bytes();
                    let (ptr, len) = bytes(&mut source);
                    g.run(SHADER, &[stage], ptr, len).unwrap();
                }
                g.run(COLOR_TARGET, &[0, 15], None, 0).unwrap();
                let pipeline = g.run(PIPELINE, &[7, 1], None, 0).unwrap();
                g.run(RELEASE, &[pipeline], None, 0).unwrap();
            }
            // The formats of the device thread come from what it draws to.
            let mut g = Game::new().unwrap();
            assert!(g.run(REHEARSE, &[70, 0, 0, 0, 0, 0, 0, 0, 252], None, 0).is_err());
        });
    }
    #[test]
    fn many_draws_in_one_call() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let target = g.run(TEXTURE, &[70, 4, 4, 1, 1, 0], None, 0).unwrap();
            // Every triangle covers one row. The base vertex picks it, the constants its color.
            const VERTEX: &str = "#include <metal_stdlib>
using namespace metal;
vertex float4 v(uint i [[vertex_id]]) {
    float top = 1 - float(i / 3) * 0.5;
    return float4(i % 3 == 1 ? 7 : -1, i % 3 == 2 ? top - 0.5 : top, 0.5, 1);
}";
            const FRAGMENT: &str = "#include <metal_stdlib>
using namespace metal;
fragment float4 f(constant float4& c [[buffer(22)]]) { return c; }";
            let mut indices = [9u32, 9, 0, 1, 2, 0, 1, 2];
            let (ptr, len) = bytes(&mut indices);
            let index = g.run(BUFFER, &[], ptr, len).unwrap();
            for indexed in [true, false] {
                let zero = 0f32.to_bits() as usize;
                g.run(
                    ATTACHMENT,
                    &[target, 2, 1, zero, zero, zero, zero, zero, 0, 0],
                    None,
                    0,
                )
                .unwrap();
                g.run(BEGIN_PASS, &[], None, 0).unwrap();
                for (stage, source) in [VERTEX, FRAGMENT].into_iter().enumerate() {
                    let mut source = source.as_bytes().to_vec();
                    let (ptr, len) = bytes(&mut source);
                    g.run(SHADER, &[stage], ptr, len).unwrap();
                }
                g.run(COLOR_TARGET, &[0, 15], None, 0).unwrap();
                let pipeline = g.run(PIPELINE, &[7, 0], None, 0).unwrap();
                g.run(BIND_PIPELINE, &[pipeline, 0, 0, 0], None, 0).unwrap();
                let mut color = [1f32.to_bits(); 4];
                let (ptr, len) = bytes(&mut color);
                g.run(BIND_BUFFER, &[22, 1], ptr, len).unwrap();
                // The first row and the third. The empty one in between draws nothing.
                let mut list: [u32; 9] = if indexed {
                    [2, 3, 0, 0, 0, 3, 5, 3, 6]
                } else {
                    [0, 3, 0, 3, 0, 0, 6, 3, 0]
                };
                let width = if indexed { 4 } else { 0 };
                let (ptr, len) = bytes(&mut list);
                g.run(DRAW_MANY, &[3, 1, 0, width, index], ptr, len)
                    .unwrap();
                let mut beyond = [6u32, 3, 0];
                let (ptr, len) = bytes(&mut beyond);
                let refused = g.run(DRAW_MANY, &[3, 1, 0, 4, index], ptr, len);
                assert!(refused.is_err());
                g.run(END_PASS, &[], None, 0).unwrap();
                let mut texels = [0u32; 16];
                let (ptr, len) = bytes(&mut texels);
                g.run(READBACK, &[target, 0, 0, 0, 4, 4, 4], ptr, len)
                    .unwrap();
                let rows = [0, 1, 2, 3].map(|row| texels[row * 4]);
                assert_eq!(rows, [!0, 0, !0, 0], "indexed {indexed}");
            }
        });
    }
    #[test]
    fn a_pass_goes_on_where_the_last_one_stopped() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let [one, other] =
                [0, 1].map(|_| g.run(TEXTURE, &[70, 4, 4, 1, 1, 0], None, 0).unwrap());
            let mut begin = |target: usize, load: usize| {
                g.run(ATTACHMENT, &[target, load, 1, 0, 0, 0, 0, 0, 0, 0], None, 0)
                    .unwrap();
                let joined = g.run(BEGIN_PASS, &[], None, 0).unwrap();
                g.run(LEAVE_PASS, &[], None, 0).unwrap();
                joined
            };
            assert_eq!(begin(one, 2), 0, "the first");
            assert_eq!(begin(one, 1), 1, "the same");
            assert_eq!(begin(one, 2), 0, "a clear");
            assert_eq!(begin(other, 1), 0, "another texture");
            assert_eq!(begin(one, 1), 0, "back again");
            g.run(SUBMIT, &[], None, 0).unwrap();
            g.run(ATTACHMENT, &[one, 1, 1, 0, 0, 0, 0, 0, 0, 0], None, 0)
                .unwrap();
            assert_eq!(g.run(BEGIN_PASS, &[], None, 0).unwrap(), 0, "a new frame");
            g.run(END_PASS, &[], None, 0).unwrap();
        });
    }
    // Every triangle covers the row that its corners name and adds the width of the picture to it, so
    // one that is drawn twice or not at all shows.
    #[test]
    fn mesh_shaders_draw_each_triangle_once() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let target = g.run(TEXTURE, &[70, 4, 4, 1, 1, 0], None, 0).unwrap();
            const MESH: &str = "#include <metal_stdlib>
using namespace metal;
struct Draw { int first, each, base, start, wide, skip, all, unused; float2 size; };
struct V { float4 at [[position]]; float c [[user(locn0)]]; };
[[mesh, max_total_threads_per_threadgroup(6)]] void m(constant Draw& d [[buffer(22)]], const device uint* order [[buffer(24)]],
    uint g [[threadgroup_position_in_grid]], uint t [[thread_index_in_threadgroup]],
    mesh<V, void, 6, 2, topology::triangle> out) {
  int n = (int(g) + d.skip) * 2 + int(t) / 3, i = d.first + n % d.each * 3 + int(t) % 3;
  if (t == 0) out.set_primitive_count(min(d.all - n, 2));
  if (n >= d.all) return;
  int k = d.wide == 0 ? i : d.wide == 4 ? int(order[i]) + d.base
      : int(order[i >> 1] >> (i & 1) * 16 & 65535) + d.base;
  float top = 1 - float(k / 3 + n / d.each + d.start) * 0.5;
  V v;
  v.at = float4(k % 3 == 1 ? 7 : -1, k % 3 == 2 ? top - 0.5 : top, 0.5, 1);
  v.c = d.size.x * d.size.y / 255;
  out.set_vertex(t, v);
  out.set_index(t, t);
}";
            const FRAGMENT: &str = "#include <metal_stdlib>
using namespace metal;
struct V { float4 at [[position]]; float c [[user(locn0)]]; };
fragment float4 f(V v [[stage_in]]) { return v.c; }";
            let mut wide = [9u32, 9, 0, 1, 2, 0, 1, 2];
            let (ptr, len) = bytes(&mut wide);
            let wide = g.run(BUFFER, &[], ptr, len).unwrap();
            let mut narrow = [9u16, 9, 0, 1, 2, 0, 1, 2];
            let (ptr, len) = bytes(&mut narrow);
            let narrow = g.run(BUFFER, &[], ptr, len).unwrap();
            for most in [None, Some(1)] {
                g.run(ATTACHMENT, &[target, 2, 1, 0, 0, 0, 0, 0, 0, 0], None, 0)
                    .unwrap();
                g.run(BEGIN_PASS, &[], None, 0).unwrap();
                for (stage, source) in [MESH, FRAGMENT].into_iter().enumerate() {
                    let mut source = source.as_bytes().to_vec();
                    let (ptr, len) = bytes(&mut source);
                    g.run(SHADER, &[stage], ptr, len).unwrap();
                }
                g.run(BLEND, &[1, 1, 0, 1, 1, 0, 0], None, 0).unwrap();
                g.run(COLOR_TARGET, &[0, 15], None, 0).unwrap();
                let pipeline = g.run(PIPELINE, &[7, 0], None, 0).unwrap();
                assert!(g.meshes && g.pipelines[&pipeline].2.unwrap()[1] == 6);
                if let Some(most) = most {
                    g.pipelines.get_mut(&pipeline).unwrap().2 = Some([most, 6]);
                }
                g.run(BIND_PIPELINE, &[pipeline, 0, 0, 0], None, 0).unwrap();
                if most.is_some() {
                    g.run(VIEWPORT, &[0, 0, 4, 4], None, 0).unwrap();
                }
                // Rows 0 and 1, once from each kind of list, then rows 2 and 3 as two instances.
                let mut list = [2i32, 3, 0, 0, 0, 3, 5, 3, 3];
                let (ptr, len) = bytes(&mut list);
                g.run(DRAW_MANY, &[3, 1, 0, 4, wide], ptr, len).unwrap();
                g.run(DRAW_MANY, &[3, 1, 0, 2, narrow], ptr, len).unwrap();
                let mut list = [0i32, 6, 0];
                let (ptr, len) = bytes(&mut list);
                g.run(DRAW_MANY, &[3, 1, 0, 0, 0], ptr, len).unwrap();
                g.run(DRAW, &[3, 3, 2, 0, 0, 2, 0], None, 0).unwrap();
                if most.is_none() {
                    // Far more than one call takes. All but the first lie outside the picture.
                    g.run(DRAW, &[3, 3, 140_001, 0, 0, 3, 0], None, 0).unwrap();
                }
                assert!(g.run(DRAW, &[4, 3, 1, 0, 0, 0, 0], None, 0).is_err());
                let mut beyond = [6i32, 3, 0];
                let (ptr, len) = bytes(&mut beyond);
                assert!(g.run(DRAW_MANY, &[3, 1, 0, 4, wide], ptr, len).is_err());
                g.run(END_PASS, &[], None, 0).unwrap();
                let mut texels = [[0u8; 4]; 16];
                let (ptr, len) = bytes(&mut texels);
                g.run(READBACK, &[target, 0, 0, 0, 4, 4, 4], ptr, len)
                    .unwrap();
                let rows = [0, 1, 2, 3].map(|row| texels[row * 4][0]);
                let last = if most.is_none() { 32 } else { 16 };
                assert_eq!(rows, [48, 48, 16, last], "at most {most:?}");
            }
        });
    }
    #[test]
    fn partial_clears_keep_the_rest() {
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let bits = |value: f32| value.to_bits() as usize;
            let float = g.run(TEXTURE, &[70, 4, 4, 1, 1, 0], None, 0).unwrap();
            let whole = g.run(TEXTURE, &[53, 4, 4, 1, 1, 0], None, 0).unwrap();
            let kept = g.run(TEXTURE, &[70, 4, 4, 1, 1, 0], None, 0).unwrap();
            let depth = g.run(TEXTURE, &[252, 4, 4, 1, 1, 0], None, 0).unwrap();
            let attach = |g: &mut Game, id, action, value: f32, slot| {
                let v = bits(value);
                g.run(
                    ATTACHMENT,
                    &[id, action, 1, v, v, v, v, v, 0, slot],
                    None,
                    0,
                )
                .unwrap();
            };
            for action in [2, CLEAR_PART] {
                let part = action == CLEAR_PART;
                attach(&mut g, float, action, if part { 1. } else { 0.2 }, 0);
                attach(&mut g, whole, action, if part { 9. } else { 4. }, 1);
                attach(&mut g, kept, if part { 1 } else { 2 }, 0.6, 2);
                attach(&mut g, depth, action, if part { 0.25 } else { 0.75 }, 0);
                g.run(BEGIN_PASS, &[], None, 0).unwrap();
                if part {
                    assert!(g.run(CLEAR_AREA, &[2, 2, 3, 1], None, 0).is_err());
                    g.run(END_PASS, &[], None, 0).unwrap();
                    attach(&mut g, float, action, 1., 0);
                    attach(&mut g, whole, action, 9., 1);
                    attach(&mut g, kept, 1, 0., 2);
                    attach(&mut g, depth, action, 0.25, 0);
                    g.run(BEGIN_PASS, &[], None, 0).unwrap();
                    g.run(CLEAR_AREA, &[1, 2, 2, 1], None, 0).unwrap();
                }
                g.run(END_PASS, &[], None, 0).unwrap();
            }
            let inside = |i: usize| i / 4 == 2 && (1..3).contains(&(i % 4));
            let read = |g: &mut Game, id| {
                let mut texels = [0u32; 16];
                let (ptr, len) = bytes(&mut texels);
                g.run(READBACK, &[id, 0, 0, 0, 4, 4, 4], ptr, len).unwrap();
                texels
            };
            let texels = [float, whole, kept].map(|id| read(&mut g, id));
            for i in 0..16 {
                let expected = if inside(i) { [!0, 9] } else { [0x33333333, 4] };
                assert_eq!([texels[0][i], texels[1][i]], expected, "{i}");
                assert_eq!(texels[2][i], 0x99999999, "{i}");
            }
            // The depth cannot be read back, so a triangle at 0.5 asks for it: it is drawn where
            // the depth is above that.
            const VERTEX: &str = "#include <metal_stdlib>
using namespace metal;
vertex float4 v(uint i [[vertex_id]]) {
    return float4(i == 1 ? 3 : -1, i == 2 ? 3 : -1, 0.5, 1);
}";
            const FRAGMENT: &str = "#include <metal_stdlib>
using namespace metal;
fragment float4 f() { return 0; }";
            attach(&mut g, kept, 1, 0., 0);
            attach(&mut g, depth, 1, 0., 0);
            g.run(BEGIN_PASS, &[], None, 0).unwrap();
            for (stage, source) in [VERTEX, FRAGMENT].into_iter().enumerate() {
                let mut source = source.as_bytes().to_vec();
                let (ptr, len) = bytes(&mut source);
                g.run(SHADER, &[stage], ptr, len).unwrap();
            }
            g.run(COLOR_TARGET, &[0, 15], None, 0).unwrap();
            let less = g.run(PIPELINE, &[1, 0], None, 0).unwrap();
            g.run(BIND_PIPELINE, &[less, 0, 0, 0], None, 0).unwrap();
            g.run(DRAW, &[3, 3, 1, 0, 0, 0, 0], None, 0).unwrap();
            g.run(END_PASS, &[], None, 0).unwrap();
            for (i, texel) in read(&mut g, kept).into_iter().enumerate() {
                assert_eq!(texel, if inside(i) { 0x99999999 } else { 0 }, "{i}");
            }
        });
    }

    // One pass writes two targets. A second, standing in for a later subpass,
    // reads the first target back as an input attachment without a sampler.
    #[test]
    fn multiple_targets_feed_a_following_pass() {
        const VERTEX: &str = "#include <metal_stdlib>
using namespace metal;
vertex float4 v(uint i [[vertex_id]]) {
    return float4(i == 1 ? 3 : -1, i == 2 ? 3 : -1, 0, 1);
}";
        const WRITE: &str = "#include <metal_stdlib>
using namespace metal;
struct Out { float4 a [[color(0)]]; float4 b [[color(1)]]; };
fragment Out f() { return {float4(40) / 255.0, float4(90) / 255.0}; }";
        const READ: &str = "#include <metal_stdlib>
using namespace metal;
fragment float4 f(float4 p [[position]], texture2d<float> t [[texture(20)]]) {
    return t.read(uint2(p.xy)) + 5.0 / 255.0;
}";
        autoreleasepool(|_| {
            let mut g = Game::new().unwrap();
            let texture = [70, 2, 2, 1, 1, 0];
            let ids = [0; 3].map(|_| g.run(TEXTURE, &texture, None, 0).unwrap());
            for (fragment, targets) in [(WRITE, &ids[..2]), (READ, &ids[2..])] {
                for (slot, id) in targets.iter().enumerate() {
                    let args = [*id, 2, 1, 0, 0, 0, 0, 0, 0, slot];
                    g.run(ATTACHMENT, &args, None, 0).unwrap();
                    assert!(g.run(ATTACHMENT, &args, None, 0).is_err());
                }
                g.run(BEGIN_PASS, &[], None, 0).unwrap();
                for (stage, source) in [VERTEX, fragment].into_iter().enumerate() {
                    let mut source = source.as_bytes().to_vec();
                    let (ptr, len) = bytes(&mut source);
                    g.run(SHADER, &[stage], ptr, len).unwrap();
                }
                for slot in 0..targets.len() {
                    g.run(COLOR_TARGET, &[slot, 15], None, 0).unwrap();
                }
                let pipeline = g.run(PIPELINE, &[7, 0], None, 0).unwrap();
                let bias = 1f32.to_bits() as usize;
                g.run(BIND_PIPELINE, &[pipeline, 0, bias, bias], None, 0)
                    .unwrap();
                if targets.len() == 1 {
                    g.run(BIND_TEXTURE, &[20, ids[0], 0], None, 0).unwrap();
                }
                g.run(DRAW, &[3, 3, 1, 0, 0, 0, 0], None, 0).unwrap();
                g.run(END_PASS, &[], None, 0).unwrap();
            }
            for (id, value) in ids.into_iter().zip([40u8, 90, 45]) {
                let mut pixels = [0u8; 16];
                let (ptr, len) = bytes(&mut pixels);
                g.run(READBACK, &[id, 0, 0, 0, 2, 2, 4], ptr, len).unwrap();
                assert_eq!(pixels, [value; 16]);
            }
        });
    }
}
