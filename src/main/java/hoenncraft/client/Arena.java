package hoenncraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import hoenncraft.GameFile;
import hoenncraft.HoennCraft;
import hoenncraft.HoennGenerator;
import hoenncraft.core.Field;
import hoenncraft.core.World;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

/**
 * The place where battles are shown. In the game a battle has a picture of its own: an open field with a round platform
 * under each side, made of whatever the ground was. Here that field is drawn over the world while the battle lasts.
 * Nothing in the world changes and nobody is moved; the Pokemon stand where they stood.
 */
final class Arena {
    private static final int REACH = Field.FAR;
    /** Where one of them stands. */
    private static final class Spot {
        int id;
        double x, y, z;
        float r;
    }
    private final List<Spot> spots = new ArrayList<>();
    private Field field;
    private int bx, bz;
    private VertexBuffer scene, sky;
    private boolean built, painted;
    private boolean water;
    /** 0 under the open sky, 1 in a cave, 2 in a building, 3 under water. */
    private int kind;
    private int plain = 0x78C8A0, light, dark, high, low, far, near;
    private double floor;
    private Vec3 middle;
    private boolean on;
    /** Fades out after the change from one picture to the other. */
    float veil;
    private static boolean broken;

    boolean on() { return on; }
    void off() {
        if (on) { veil = 1; Minecraft.getInstance().getEntityRenderDispatcher().setRenderShadow(true); }
        on = false;
        spots.clear();
        seen = List.of();
        field = null;
        known.clear();
        if (scene != null) scene.close();
        if (sky != null) sky.close();
        scene = sky = null;
    }
    /** Those who fight. Their shadows are drawn here, so that nobody else leaves one behind. */
    private List<? extends Entity> seen = List.of();

    /**
     * @param fighters everybody who takes part and can be seen
     * @param way from the player's side to the other
     */
    void tick(Level level, List<? extends Entity> fighters, Vec3 way) {
        if (broken || shaders()) { off(); return; }
        if (!on && fighters.size() < 2) return;
        seen = List.copyOf(fighters);
        for (Entity e : fighters) {
            Spot at = null;
            for (Spot s : spots) if (s.id == e.getId()) at = s;
            double y = stands(level, e);
            if (at == null) {
                // The next one comes out where the last one was.
                for (Spot s : spots) if ((s.x - e.getX()) * (s.x - e.getX()) + (s.z - e.getZ()) * (s.z - e.getZ()) < 4 && fighters.stream().noneMatch(o -> o.getId() == s.id)) at = s;
                if (at == null) spots.add(at = new Spot());
                at.id = e.getId();
                at.x = e.getX(); at.y = y; at.z = e.getZ();
            } else if ((at.x - e.getX()) * (at.x - e.getX()) + (at.z - e.getZ()) * (at.z - e.getZ()) > 2.2 || Math.abs(at.y - y) > 0.6) { at.x = e.getX(); at.y = y; at.z = e.getZ(); }
            at.r = Math.max(at.r, Mth.clamp(e.getBbWidth() * 0.75F + 0.9F, 1.4F, 4));
        }
        spots.removeIf(s -> spots.size() > 2 && fighters.stream().noneMatch(e -> e.getId() == s.id));
        if (spots.isEmpty()) return;
        // Once it has begun, the place stays where it is; only when somebody ends up lower it follows them down.
        double x = 0, z = 0, low = 999;
        for (Spot s : spots) { x += s.x; z += s.z; low = Math.min(low, s.y - 0.12); }
        floor = on ? Math.min(floor, low) : low;
        if (on) return;
        middle = new Vec3(x / spots.size(), floor, z / spots.size());
        on = true;
        veil = 1;
        look(way);
    }

    /** The height of the ground below somebody, who may be flying. */
    private static double stands(Level level, Entity e) {
        Vec3 from = e.position().add(0, 0.6, 0);
        HitResult hit = level.clip(new ClipContext(from, from.add(0, -4.6, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, e));
        return hit.getType() == HitResult.Type.MISS ? e.getY() : Math.min(e.getY(), hit.getLocation().y);
    }

    private static boolean shaders() {
        if (!net.neoforged.fml.ModList.get().isLoaded("iris") && !net.neoforged.fml.ModList.get().isLoaded("oculus")) return false;
        try {
            Object api = Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("getInstance").invoke(null);
            return (boolean) Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("isShaderPackInUse").invoke(api);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException none) {
            return false;
        }
    }

    // ---- what it is made of ----

    private void look(Vec3 way) {
        World world = GameFile.world();
        bx = Mth.floor(middle.x);
        bz = Mth.floor(middle.z);
        List<double[]> stand = new ArrayList<>();
        for (Spot s : spots) stand.add(new double[] {s.x - bx, s.z - bz, s.r});
        field = world == null ? null : new Field(world, bx, (int) Math.round(floor + 0.12), bz, way.x, way.z, stand);
        water = field != null && field.water;
        for (int k = 0; k < 4; k++) tops[k] = field == null || field.ground == null ? null : top(field.ground[k]);
        plain = water ? 0x4890D8 : average();
        paint(field == null ? 0 : field.kind);
        built = false;
    }
    /** Colours for the open air, a cave, a building or the bottom of the sea, all taken from the ground itself. */
    void paint(int kind) {
        this.kind = kind;
        light = mix(plain, 0xFFFFFF, 0.38F);
        dark = mix(plain, 0x202038, 0.38F);
        switch (kind) {
            case 1 -> { high = mix(plain, 0x100C18, 0.86F); low = mix(plain, 0x181420, 0.52F); far = mix(plain, 0x181420, 0.68F); near = mix(plain, 0x100C18, 0.8F); }
            case 2 -> { high = mix(plain, 0xFFFFFF, 0.8F); low = mix(plain, 0xFFFFFF, 0.5F); far = mix(plain, 0xFFFFFF, 0.62F); near = mix(plain, 0x404060, 0.3F); }
            case 3 -> { high = 0x5098D8; low = 0x184878; far = 0x205890; near = 0x103860; }
            default -> { high = 0x70B0F0; low = 0xE0F4F8; far = mix(mix(plain, 0x306050, 0.4F), 0xD0ECF4, 0.45F); near = mix(plain, 0x204838, 0.5F); }
        }
        painted = false;
    }

    /** One side of a block: its picture and where each corner of the block is in it. */
    private record Top(TextureAtlasSprite sprite, float[] u, float[] v) { }
    private final Top[] tops = new Top[4];
    private final Map<String, Top> known = new HashMap<>();
    private Top top(String block) { return known.computeIfAbsent(block, b -> top(HoennGenerator.state(b), Direction.UP)); }
    private static Top top(BlockState state, Direction side) {
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        List<BakedQuad> quads = new ArrayList<>(model.getQuads(state, side, RandomSource.create(42)));
        if (quads.isEmpty()) for (BakedQuad q : model.getQuads(state, null, RandomSource.create(42))) if (q.getDirection() == side) quads.add(q);
        if (quads.isEmpty()) return null;
        BakedQuad q = quads.get(0);
        int[] data = q.getVertices();
        int stride = data.length / 4;
        float[] u = new float[4], v = new float[4];
        for (int k = 0; k < 4; k++) {
            float x = Float.intBitsToFloat(data[k * stride]), z = Float.intBitsToFloat(data[k * stride + (side == Direction.UP ? 2 : 1)]);
            int corner = (x > 0.5F ? 1 : 0) + (z > 0.5F ? 2 : 0);
            u[corner] = Float.intBitsToFloat(data[k * stride + 4]);
            v[corner] = Float.intBitsToFloat(data[k * stride + 5]);
        }
        return new Top(q.getSprite(), u, v);
    }
    private int average() {
        long r = 0, g = 0, b = 0;
        int n = 0;
        for (Top t : tops) if (t != null) for (int y = 0; y < t.sprite.contents().height(); y++) for (int x = 0; x < t.sprite.contents().width(); x++) {
            int c = t.sprite.getPixelRGBA(0, x, y);
            if (c >>> 24 < 128) continue;
            r += c & 255; g += c >> 8 & 255; b += c >> 16 & 255;
            n++;
        }
        return n == 0 ? 0x78C8A0 : (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    }
    private static int mix(int a, int b, float t) {
        int r = (int) Mth.lerp(t, a >> 16 & 255, b >> 16 & 255), g = (int) Mth.lerp(t, a >> 8 & 255, b >> 8 & 255), c = (int) Mth.lerp(t, a & 255, b & 255);
        return r << 16 | g << 8 | c;
    }

    // ---- drawing ----

    private BufferBuilder out;
    private double cx, cy, cz;

    /** The world has been drawn, but nobody in it yet: from here on there is only the arena. */
    void render(RenderLevelStageEvent event) {
        if (!on || broken || event.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) return;
        Vec3 eye = event.getCamera().getPosition();
        cx = eye.x; cy = eye.y; cz = eye.z;
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        try {
            view.set(event.getModelViewMatrix());
            RenderSystem.applyModelViewMatrix();
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableDepthTest();
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.clear(256, Minecraft.ON_OSX);
            Minecraft.getInstance().getEntityRenderDispatcher().setRenderShadow(false);
            RenderSystem.disableBlend();
            build();
            Matrix4f at = new Matrix4f(event.getModelViewMatrix()).translate((float) (bx - cx), (float) (floor - cy), (float) (bz - cz));
            sky.bind();
            sky.drawWithShader(at, event.getProjectionMatrix(), GameRenderer.getPositionColorShader());
            if (scene != null) {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
                scene.bind();
                scene.drawWithShader(at, event.getProjectionMatrix(), GameRenderer.getPositionTexColorShader());
                RenderSystem.disableBlend();
            }
            VertexBuffer.unbind();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            out = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (Spot s : spots) {
                // Two that stand close together each have a smaller one.
                float room = s.r;
                for (Spot o : spots) if (o != s) room = Math.min(room, (float) Math.sqrt((o.x - s.x) * (o.x - s.x) + (o.z - s.z) * (o.z - s.z)) / 2 - 0.1F);
                platform(s, Math.max(0.9F, room));
            }
            send();
            // Further away the ground loses itself in the distance.
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            out = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            if (field == null || field.wall == null) haze();
            shadows(event.getPartialTick().getGameTimeDeltaPartialTick(false));
            send();
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            Minecraft.getInstance().getEntityRenderDispatcher().setRenderShadow(true);
            on = false;
            HoennCraft.LOG.warn("Battles are shown in the world itself", e);
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }
    private void send() {
        MeshData mesh = out.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }
    private void put(double x, double y, double z, int rgb, int alpha) { out.addVertex((float) (x - cx), (float) (y - cy), (float) (z - cz)).setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha); }
    private void flat(double x0, double z0, double x1, double z1, double y, int rgb) { put(x0, y, z0, rgb, 255); put(x0, y, z1, rgb, 255); put(x1, y, z1, rgb, 255); put(x1, y, z0, rgb, 255); }

    /** Everything that stays the same during a battle is put together once, counted from the middle block. */
    private void build() {
        if (built && painted) return;
        double ex = cx, ey = cy, ez = cz;
        cx = bx; cy = floor; cz = bz;
        try {
            if (!painted) {
                sky = upload(sky, DefaultVertexFormat.POSITION_COLOR, () -> { backdrop(); lawn(); });
                painted = true;
            }
            if (!built) {
                scene = field == null ? null : upload(scene, DefaultVertexFormat.POSITION_TEX_COLOR, () -> { pictures(); walls(); for (Field.Put p : field.blocks) block(p); });
                built = true;
            }
        } finally { cx = ex; cy = ey; cz = ez; }
    }
    private VertexBuffer upload(VertexBuffer old, VertexFormat format, Runnable draw) {
        if (old != null) old.close();
        try (ByteBufferBuilder memory = new ByteBufferBuilder(1 << 21)) {
            out = new BufferBuilder(memory, VertexFormat.Mode.QUADS, format);
            draw.run();
            MeshData mesh = out.build();
            if (mesh == null) return null;
            VertexBuffer made = new VertexBuffer(VertexBuffer.Usage.STATIC);
            made.bind();
            made.upload(mesh);
            VertexBuffer.unbind();
            return made;
        }
    }
    private static final Direction[] SIDES = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN};
    private void block(Field.Put p) {
        BlockState state = HoennGenerator.state(p.block());
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        RandomSource random = RandomSource.create(42);
        for (int k = 0; k < 6; k++) if ((p.faces() >> k & 1) == 1) for (BakedQuad q : model.getQuads(state, SIDES[k], random)) quad(q, p);
        if (p.faces() == Field.ALL) for (BakedQuad q : model.getQuads(state, null, random)) quad(q, p);
    }
    private void quad(BakedQuad q, Field.Put p) {
        int[] data = q.getVertices();
        int stride = data.length / 4;
        int shade = (int) (255 * (q.isShade() ? switch (q.getDirection()) { case UP -> 1F; case DOWN -> 0.5F; case NORTH, SOUTH -> 0.8F; default -> 0.65F; } : 1F) * (kind == 1 ? 0.86F : 1));
        for (int k = 0; k < 4; k++) out.addVertex(p.x() + Float.intBitsToFloat(data[k * stride]), p.y() + Float.intBitsToFloat(data[k * stride + 1]), p.z() + Float.intBitsToFloat(data[k * stride + 2]))
            .setUv(Float.intBitsToFloat(data[k * stride + 4]), Float.intBitsToFloat(data[k * stride + 5])).setColor(shade, shade, shade, 255);
    }
    /** The walls of the building, a little larger than life. */
    private void walls() {
        if (field.wall == null) return;
        int n = 16;
        float r = Field.ROOM, size = 2 * r / n;
        for (int k = 0; k < n; k++) for (int y = 0; y < 4; y++) {
            String b = field.wall[k & 1][y];
            Top t = known.computeIfAbsent(b + " side", x -> top(HoennGenerator.state(b), Direction.SOUTH));
            if (t == null) continue;
            for (int side = 0; side < 4; side++) for (int c = 0; c < 4; c++) {
                int corner = c == 0 ? 0 : c == 1 ? 1 : c == 2 ? 3 : 2, shade = side % 2 == 0 ? 245 : 220;
                float along = -r + (k + (corner & 1)) * size, high = (y + (corner >> 1)) * size, x = side == 0 ? along : side == 1 ? r : side == 2 ? -along : -r, z = side == 0 ? -r : side == 1 ? along : side == 2 ? r : -along;
                out.addVertex(x, high, z).setUv(t.u[corner], t.v[corner]).setColor(shade, shade, shade, 255);
            }
        }
    }

    /** Bands of colour like those behind every battle in the game, with hills, rocks or a wall in front of them. */
    private void backdrop() {
        int sides = 72, bands = 14;
        double top = floor + 30, r = REACH + 2;
        for (int k = 0; k < sides; k++) {
            double a = Math.PI * 2 * k / sides, b = Math.PI * 2 * (k + 1) / sides, xa = middle.x + Math.cos(a) * r, za = middle.z + Math.sin(a) * r, xb = middle.x + Math.cos(b) * r, zb = middle.z + Math.sin(b) * r;
            for (int i = 0; i < bands; i++) {
                double y0 = i == 0 ? floor - 6 : floor + 30.0 * i / bands, y1 = floor + 30.0 * (i + 1) / bands;
                int c = mix(low, high, Math.min(1, i / (bands * 0.6F)));
                if ((i & 1) == 1) c = mix(c, 0xFFFFFF, kind == 1 ? 0.03F : 0.12F);
                put(xa, y0, za, c, 255); put(xa, y1, za, c, 255); put(xb, y1, zb, c, 255); put(xb, y0, zb, c, 255);
            }
            put(xa, top, za, high, 255); put(middle.x, top, middle.z, high, 255); put(middle.x, top, middle.z, high, 255); put(xb, top, zb, high, 255);
        }
        if (field != null && field.wall != null) return;
        if (kind == 2) { for (int k = 0; k < sides; k++) { fence(k, sides, r - 0.6, 1.1, near); fence(k, sides, r - 0.7, 0.35, mix(near, 0x202038, 0.35F)); if (k % 6 == 0) fence(k, sides * 4, r - 0.5, 14, far, k * 4); } return; }
        int n = 120;
        for (int k = 0; k < n; k++) {
            double one = wave(k, n, 3, 5, 7), two = wave(k, n, 4, 9, 13);
            fence(k, n, r - 1, step((kind == 1 ? 12 : 6) + one * (kind == 1 ? 5 : 3.2)), far);
            if (!water || kind == 1) fence(k, n, r - 2, step((kind == 1 ? 5 : 2.4) + two * (kind == 1 ? 3 : 1.2)), near);
        }
    }
    private static double step(double h) { return Math.max(0.5, Math.round(h * 2) / 2.0); }
    private static double wave(int k, int n, int a, int b, int c) { double t = Math.PI * 2 * k / n; return (Math.sin(t * a + 1) + Math.sin(t * b + 2.3) * 0.7 + Math.sin(t * c + 0.4) * 0.45) / 1.5; }
    private void fence(int k, int n, double r, double high, int rgb) { fence(0, n, r, high, rgb, k); }
    private void fence(int zero, int n, double r, double high, int rgb, int k) {
        double a = Math.PI * 2 * k / n, b = Math.PI * 2 * (k + 1) / n, xa = middle.x + Math.cos(a) * r, za = middle.z + Math.sin(a) * r, xb = middle.x + Math.cos(b) * r, zb = middle.z + Math.sin(b) * r;
        put(xa, floor - 1, za, rgb, 255); put(xa, floor + high, za, rgb, 255); put(xb, floor + high, zb, rgb, 255); put(xb, floor - 1, zb, rgb, 255);
    }

    /** What the ground is made of at one place: null as in the middle, "" for water. */
    private String floor(int dx, int dz) { return field == null || dx < -REACH || dz < -REACH || dx >= REACH || dz >= REACH ? null : field.floor[(dz + REACH) * Field.SIDE + dx + REACH]; }
    private static boolean outside(int dx, int dz) { return dx * dx + dz * dz > REACH * REACH; }
    /** Water, or ground that has no picture. */
    private void lawn() {
        for (int dz = -REACH; dz <= REACH; dz++) for (int dx = -REACH; dx <= REACH; dx++) {
            String own = floor(dx, dz);
            if (outside(dx, dz) || own == null && tops[0] != null || own != null && !own.isEmpty()) continue;
            int x = bx + dx, z = bz + dz, wave = Math.floorMod(x + (z & 1) * 3 + (z >> 1) * 5, 7), c = water || own != null ? 0x4890D8 : plain;
            flat(x, z, x + 1, z + 1, floor, wave == 0 ? mix(c, 0xFFFFFF, 0.25F) : wave == 3 ? mix(c, 0x103070, 0.12F) : c);
        }
    }
    private void pictures() {
        for (int dz = -REACH; dz <= REACH; dz++) for (int dx = -REACH; dx <= REACH; dx++) {
            if (outside(dx, dz) || field.wall != null && (dx < -Field.ROOM || dz < -Field.ROOM || dx >= Field.ROOM || dz >= Field.ROOM)) continue;
            int x = bx + dx, z = bz + dz;
            String own = floor(dx, dz);
            Top t = own == null ? tops[(x & 1) + (z & 1) * 2] : own.isEmpty() ? null : top(own);
            if (t == null) continue;
            corner(x, z, t, 0); corner(x, z, t, 2); corner(x, z, t, 3); corner(x, z, t, 1);
        }
    }
    private void corner(int x, int z, Top t, int k) {
        out.addVertex((float) (x + (k & 1) - cx), (float) (floor - cy), (float) (z + (k >> 1) - cz)).setUv(t.u[k], t.v[k]).setColor(255, 255, 255, 255);
    }
    private void haze() {
        int sides = 48;
        double from = 17, to = REACH + 1, y = floor + 0.01;
        for (int k = 0; k < sides; k++) {
            double a = Math.PI * 2 * k / sides, b = Math.PI * 2 * (k + 1) / sides;
            int c = water || kind != 0 ? low : mix(plain, low, 0.55F);
            put(middle.x + Math.cos(a) * from, y, middle.z + Math.sin(a) * from, c, 0);
            put(middle.x + Math.cos(a) * to, y, middle.z + Math.sin(a) * to, c, 210);
            put(middle.x + Math.cos(b) * to, y, middle.z + Math.sin(b) * to, c, 210);
            put(middle.x + Math.cos(b) * from, y, middle.z + Math.sin(b) * from, c, 0);
        }
    }

    private void shadows(float partial) {
        for (Entity e : seen) {
            Spot at = null;
            for (Spot s : spots) if (s.id == e.getId()) at = s;
            if (at == null || !e.isAlive()) continue;
            double x = Mth.lerp(partial, e.xOld, e.getX()), z = Mth.lerp(partial, e.zOld, e.getZ()), r = Mth.clamp(e.getBbWidth() * 0.62, 0.3, 2.5), y = at.y + 0.004;
            for (int k = 0; k < 16; k++) {
                double a = Math.PI * k / 8, b = Math.PI * (k + 1) / 8;
                put(x, y, z, 0x101020, 90);
                put(x, y, z, 0x101020, 90);
                put(x + Math.cos(a) * r, y, z + Math.sin(a) * r, 0x101020, 70);
                put(x + Math.cos(b) * r, y, z + Math.sin(b) * r, 0x101020, 70);
            }
        }
    }

    /** A round platform with rings, out of small squares like everything else here. */
    private void platform(Spot s, float size) {
        double px = 0.125, top = s.y - 0.012;
        int n = (int) Math.ceil(size / px);
        double x0 = Math.round(s.x / px) * px, z0 = Math.round(s.z / px) * px;
        int[] rings = {mix(plain, 0xFFFFFF, 0.55F), light, mix(light, dark, 0.35F), dark};
        float[] sizes = {0.5F, 0.8F, 0.92F, 1};
        for (int j = -n; j < n; j++) {
            double z = (j + 0.5) * px, before = 0;
            for (int q = 0; q < 4; q++) {
                double r = size * sizes[q], half = r * r - z * z <= 0 ? 0 : Math.round(Math.sqrt(r * r - z * z) / px) * px;
                if (half > before) {
                    if (before == 0) flat(x0 - half, z0 + j * px, x0 + half, z0 + (j + 1) * px, top, rings[q]);
                    else { flat(x0 - half, z0 + j * px, x0 - before, z0 + (j + 1) * px, top, rings[q]); flat(x0 + before, z0 + j * px, x0 + half, z0 + (j + 1) * px, top, rings[q]); }
                    before = half;
                }
            }
            if (before == 0) continue;
            // Its rim, down to the ground.
            int side = mix(dark, 0x101020, 0.3F), end = mix(dark, 0x101020, 0.15F);
            for (int d = -1; d <= 1; d += 2) { double x = x0 + d * before; put(x, floor, z0 + j * px, side, 255); put(x, top, z0 + j * px, side, 255); put(x, top, z0 + (j + 1) * px, side, 255); put(x, floor, z0 + (j + 1) * px, side, 255); }
            double next = half(size, (j + 1.5) * px, px), last = half(size, (j - 0.5) * px, px);
            if (next < before) for (int d = -1; d <= 1; d += 2) wall(x0 + d * next, x0 + d * before, z0 + (j + 1) * px, top, end);
            if (last < before) for (int d = -1; d <= 1; d += 2) wall(x0 + d * last, x0 + d * before, z0 + j * px, top, end);
        }
    }
    private static double half(double r, double z, double px) { return r * r - z * z <= 0 ? 0 : Math.round(Math.sqrt(r * r - z * z) / px) * px; }
    private void wall(double x0, double x1, double z, double top, int rgb) { put(x0, floor, z, rgb, 255); put(x0, top, z, rgb, 255); put(x1, top, z, rgb, 255); put(x1, floor, z, rgb, 255); }
}
