package com.asdrucorp.intellip.presenter;

import com.asdrucorp.intellip.pixelart.Colors;
import com.asdrucorp.intellip.pixelart.History;
import com.asdrucorp.intellip.pixelart.Palette;
import com.asdrucorp.intellip.pixelart.PixelArtFiles;
import com.asdrucorp.intellip.pixelart.Pixels;
import com.asdrucorp.intellip.pixelart.Raster;
import com.asdrucorp.intellip.pixelart.Raster.Point;
import com.asdrucorp.intellip.pixelart.Selection;
import com.asdrucorp.intellip.pixelart.Sprite;
import com.asdrucorp.intellip.presenter.PixelEditorView.Button;
import com.asdrucorp.intellip.presenter.PixelEditorView.ColorState;
import com.asdrucorp.intellip.presenter.PixelEditorView.LayerRow;
import com.asdrucorp.intellip.presenter.PixelEditorView.Modifiers;
import com.asdrucorp.intellip.presenter.PixelEditorView.Option;
import com.asdrucorp.intellip.presenter.PixelEditorView.Tool;
import com.asdrucorp.intellip.presenter.PixelEditorView.ToolState;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Drives one {@link PixelEditorView}: the tools, layers, palette, colors and undo history of one PNG, opened and saved
 * through {@link PixelArtFiles}. Created by {@link EditorPresenter} for each image tab. All calls happen on the UI thread.
 *
 * <p>The sprite on screen ({@link #sprite}) is either the history's current state or a preview of a gesture in
 * progress (a stroke, a moved selection, a color being dragged), which becomes a history step when it ends. The file
 * is modified while the committed state is not the one last loaded or saved.
 */
public final class PixelEditorPresenter implements PixelEditorView.Listener {

    /** What the editor asks of the rest of the IDE. */
    public interface Host {
        /** The open project's folder, where sidecars are kept. */
        Optional<Path> root();

        /** Shows a short message in the status bar. */
        void showMessage(String message);
    }

    /** The largest brush. */
    public static final int MAX_BRUSH = 8;
    /** The largest canvas side. */
    public static final int MAX_SIZE = 2048;

    /**
     * Pixels lifted off the active layer (or pasted) that move with the move tool until another edit. {@code selected}:
     * they came from a selection, which moves along; else the whole layer moves and nothing shows as selected.
     */
    private record Floating(Pixels pixels, int x, int y, Sprite base, boolean selected) {
    }

    /** A gesture between press and release. */
    private record Gesture(Tool tool, Button button, Point start, Sprite base, List<Point> path, Selection selection,
                           Modifiers modifiers, Point last) {
    }

    private final PixelEditorView view;
    private final PixelArtFiles files;
    private final Host host;

    private History history;
    private Sprite sprite;
    private Sprite saved;
    private PixelArtFiles.Stamp stamp;
    private Selection selection;
    private Floating floating;
    private Gesture gesture;
    /** Where the last pencil or eraser stroke ended, for Shift+click lines. */
    private Point lastPoint;

    private Tool tool = Tool.PENCIL;
    private int brushSize = 1;
    private final Set<Option> options = EnumSet.of(Option.CONTIGUOUS);
    private int primary = 0xFF000000;
    private int secondary = Colors.TRANSPARENT;
    private Button target = Button.PRIMARY;
    private int editingSwatch = -1;

    public PixelEditorPresenter(PixelEditorView view, PixelArtFiles files, Host host) {
        this.view = view;
        this.files = files;
        this.host = host;
        view.setListener(this);
    }

    /** Reads {@code png} and shows it; the undo history starts over. */
    public void open(Path png) throws IOException {
        PixelArtFiles.Loaded loaded = files.load(host.root().orElse(null), png);
        stamp = loaded.stamp();
        history = new History(loaded.sprite());
        sprite = loaded.sprite();
        // An empty file is no PNG yet: it counts as modified, so leaving its tab writes a real image.
        saved = loaded.stamp().size() == 0 ? null : sprite;
        selection = Selection.none(sprite.width(), sprite.height());
        floating = null;
        gesture = null;
        lastPoint = null;
        editingSwatch = -1;
        if (!sprite.palette().isEmpty() && primary == 0xFF000000) {
            primary = darkest(sprite.palette());
        }
        showAll();
    }

    private static int darkest(List<Integer> palette) {
        return palette.stream().filter(color -> Colors.alpha(color) == 255)
                .min(Comparator.comparingDouble(Colors::luma)).orElse(0xFF000000);
    }

    /** Writes the image and its sidecar to {@code png}. */
    public void save(Path png) throws IOException {
        settle();
        stamp = files.save(host.root().orElse(null), png, history.current());
        saved = history.current();
    }

    /** Whether there are edits that were not saved. */
    public boolean modified() {
        return history != null && history.current() != saved;
    }

    /** Reads {@code png} again if it changed on disk and has no unsaved edits here; returns whether it did. */
    public boolean reloadIfChanged(Path png) throws IOException {
        if (history == null || modified() || gesture != null || files.stamp(png).equals(stamp)) {
            return false;
        }
        open(png);
        return true;
    }

    // ----------------------------------------------------------------------------------------------- canvas gestures

    @Override
    public void onPress(int x, int y, Button button, Modifiers modifiers) {
        if (history == null || gesture != null) {
            return;
        }
        Point point = new Point(x, y);
        Tool used = modifiers.alt() && paints(tool) ? Tool.EYEDROPPER : tool;
        if (used != Tool.MOVE) {
            settle();
        }
        Sprite base = history.current();
        switch (used) {
            case PENCIL, ERASER -> {
                if (!canPaint()) {
                    return;
                }
                List<Point> path = new ArrayList<>();
                if (modifiers.shift() && lastPoint != null) {
                    path.addAll(Raster.line(lastPoint.x(), lastPoint.y(), x, y));
                } else {
                    path.add(point);
                }
                gesture = new Gesture(used, button, point, base, path, selection, modifiers, point);
                previewStroke();
            }
            case LINE -> {
                if (!canPaint()) {
                    return;
                }
                gesture = new Gesture(used, button, point, base, new ArrayList<>(List.of(point)), selection, modifiers,
                        point);
                previewStroke();
            }
            case FILL -> {
                if (!canPaint() || !sprite.activeLayer().pixels().contains(x, y)) {
                    return;
                }
                Pixels pixels = base.activeLayer().pixels().copy();
                Raster.fill(pixels, Raster.region(pixels, x, y, options.contains(Option.CONTIGUOUS), selection),
                        colorOf(button));
                commit(base.withActivePixels(pixels));
            }
            case EYEDROPPER -> {
                pick(point, button);
                gesture = new Gesture(used, button, point, base, List.of(), selection, modifiers, point);
            }
            case SELECT -> {
                gesture = new Gesture(used, button, point, base, List.of(), selection, modifiers, point);
                applySelection(Selection.rectangle(sprite.width(), sprite.height(), x, y, x, y));
            }
            case WAND -> applySelection(Raster.region(base.activeLayer().pixels(), x, y,
                    options.contains(Option.CONTIGUOUS), Selection.none(sprite.width(), sprite.height())), modifiers);
            case MOVE -> startMove(point, button, modifiers);
        }
    }

    @Override
    public void onDrag(int x, int y) {
        Gesture current = gesture;
        if (current == null) {
            return;
        }
        Point point = new Point(x, y);
        if (point.equals(current.last())) {
            return;
        }
        switch (current.tool()) {
            case PENCIL, ERASER -> {
                current.path().addAll(Raster.line(current.last().x(), current.last().y(), x, y));
                gesture = withLast(current, point);
                previewStroke();
            }
            case LINE -> {
                current.path().clear();
                current.path().addAll(Raster.line(current.start().x(), current.start().y(), x, y));
                gesture = withLast(current, point);
                previewStroke();
            }
            case EYEDROPPER -> {
                pick(point, current.button());
                gesture = withLast(current, point);
            }
            case SELECT -> {
                gesture = withLast(current, point);
                applySelection(Selection.rectangle(sprite.width(), sprite.height(), current.start().x(),
                        current.start().y(), x, y));
            }
            case MOVE -> {
                gesture = withLast(current, point);
                previewMove(x - current.start().x(), y - current.start().y());
            }
            default -> {
            }
        }
    }

    @Override
    public void onRelease(int x, int y) {
        Gesture current = gesture;
        if (current == null) {
            return;
        }
        onDrag(x, y);
        current = gesture;
        gesture = null;
        switch (current.tool()) {
            case PENCIL, ERASER, LINE -> {
                lastPoint = current.last();
                commit(sprite);
            }
            case SELECT -> {
                boolean click = current.start().equals(current.last());
                if (click && !current.modifiers().shift() && !current.modifiers().ctrl()) {
                    selection = Selection.none(sprite.width(), sprite.height());
                    view.showSelection(selection);
                }
            }
            case MOVE -> {
                if (floating != null) {
                    int dx = current.last().x() - current.start().x();
                    int dy = current.last().y() - current.start().y();
                    floating = new Floating(floating.pixels(), floating.x() + dx, floating.y() + dy, floating.base(),
                            floating.selected());
                    history.push(sprite);
                    showHistoryState();
                }
            }
            default -> {
            }
        }
    }

    private static Gesture withLast(Gesture gesture, Point last) {
        return new Gesture(gesture.tool(), gesture.button(), gesture.start(), gesture.base(), gesture.path(),
                gesture.selection(), gesture.modifiers(), last);
    }

    private static boolean paints(Tool tool) {
        return tool == Tool.PENCIL || tool == Tool.ERASER || tool == Tool.FILL || tool == Tool.LINE;
    }

    private boolean canPaint() {
        if (!sprite.activeLayer().visible()) {
            host.showMessage("The layer " + sprite.activeLayer().name() + " is hidden");
            return false;
        }
        return true;
    }

    private int colorOf(Button button) {
        return button == Button.PRIMARY ? primary : secondary;
    }

    /** Shows the stroke in progress drawn on the active layer as it was at the press. */
    private void previewStroke() {
        Gesture current = gesture;
        Pixels pixels = current.base().activeLayer().pixels().copy();
        boolean eraser = current.tool() == Tool.ERASER;
        boolean pixelPerfect = current.tool() != Tool.LINE && options.contains(Option.PIXEL_PERFECT);
        Raster.dab(pixels, Raster.cleanPath(current.path(), pixelPerfect), brushSize,
                eraser ? Colors.TRANSPARENT : colorOf(current.button()),
                eraser ? Raster.Paint.REPLACE : Raster.Paint.BLEND,
                new Raster.Mirror(options.contains(Option.MIRROR_X), options.contains(Option.MIRROR_Y)),
                current.selection());
        sprite = current.base().withActivePixels(pixels);
        view.showImage(sprite.composite());
    }

    private void pick(Point point, Button button) {
        if (!sprite.activeLayer().pixels().contains(point.x(), point.y())) {
            return;
        }
        int color = sprite.composite().get(point.x(), point.y());
        if (button == Button.PRIMARY) {
            primary = color;
        } else {
            secondary = color;
        }
        editingSwatch = -1;
        showColors();
    }

    /** Applies a selection shape with the press's modifiers: Shift adds, Ctrl subtracts, else it replaces. */
    private void applySelection(Selection shape) {
        applySelection(shape, gesture.modifiers(), gesture.selection());
    }

    private void applySelection(Selection shape, Modifiers modifiers) {
        applySelection(shape, modifiers, selection);
    }

    private void applySelection(Selection shape, Modifiers modifiers, Selection before) {
        if (modifiers.shift()) {
            selection = before.union(shape);
        } else if (modifiers.ctrl()) {
            selection = before.minus(shape);
        } else {
            selection = shape;
        }
        view.showSelection(selection);
    }

    /**
     * Starts moving: the floating pixels if there are some under the press, else the selected pixels of the active
     * layer (all of it when nothing is selected), which are lifted off it.
     */
    private void startMove(Point point, Button button, Modifiers modifiers) {
        boolean inside = selection.isEmpty() || selection.contains(point.x(), point.y());
        if (!inside) {
            return;
        }
        if (floating == null) {
            if (!canPaint()) {
                return;
            }
            Sprite base = history.current();
            Selection area = selection.isEmpty() ? Selection.all(base.width(), base.height()) : selection;
            Pixels lifted = area.copyOf(base.activeLayer().pixels()).orElseThrow();
            Selection.Bounds bounds = area.bounds().orElseThrow();
            Pixels rest = base.activeLayer().pixels().copy();
            area.clear(rest);
            floating = new Floating(lifted, bounds.x(), bounds.y(), base.withActivePixels(rest), !selection.isEmpty());
        }
        gesture = new Gesture(Tool.MOVE, button, point, sprite, List.of(), selection, modifiers, point);
    }

    private void previewMove(int dx, int dy) {
        Floating moving = floating;
        if (moving == null) {
            return;
        }
        Pixels pixels = moving.base().activeLayer().pixels().copy();
        pixels.stamp(moving.pixels(), moving.x() + dx, moving.y() + dy);
        sprite = moving.base().withActivePixels(pixels);
        view.showImage(sprite.composite());
        if (moving.selected()) {
            selection = gesture.selection().offset(dx, dy);
            view.showSelection(selection);
        }
    }

    /** Ends a floating selection: its pixels stay where they were put. */
    private void settle() {
        floating = null;
    }

    // ----------------------------------------------------------------------------------------------- tools and colors

    @Override
    public void onToolSelected(Tool newTool) {
        if (newTool != Tool.MOVE) {
            settle();
        }
        tool = newTool;
        showTool();
    }

    @Override
    public void onBrushSizeChanged(int size) {
        brushSize = Math.clamp(size, 1, MAX_BRUSH);
        showTool();
    }

    @Override
    public void onOptionChanged(Option option, boolean enabled) {
        if (enabled) {
            options.add(option);
        } else {
            options.remove(option);
        }
        showTool();
    }

    @Override
    public void onColorEdited(int argb, boolean committed) {
        if (target == Button.PRIMARY) {
            primary = argb;
        } else {
            secondary = argb;
        }
        if (editingSwatch >= 0 && history != null && editingSwatch < history.current().palette().size()) {
            List<Integer> palette = Palette.set(history.current().palette(), editingSwatch, argb);
            Sprite edited = history.current().withPalette(palette);
            if (committed) {
                editingSwatch = palette.indexOf(argb);
                commit(edited);
            } else {
                sprite = edited;
                view.showPalette(sprite.palette(), used());
            }
        }
        showColors();
    }

    @Override
    public void onColorTargetSelected(Button newTarget) {
        target = newTarget;
        editingSwatch = -1;
        showColors();
    }

    @Override
    public void onColorsSwapped() {
        int swap = primary;
        primary = secondary;
        secondary = swap;
        editingSwatch = -1;
        showColors();
    }

    @Override
    public void onSwatchPicked(int index, Button button) {
        List<Integer> palette = sprite.palette();
        if (index < 0 || index >= palette.size()) {
            return;
        }
        if (button == Button.PRIMARY) {
            primary = palette.get(index);
        } else {
            secondary = palette.get(index);
        }
        if (index != editingSwatch || button != target) {
            editingSwatch = -1;
        }
        showColors();
    }

    @Override
    public void onSwatchEditRequested(int index) {
        List<Integer> palette = sprite.palette();
        if (index < 0 || index >= palette.size()) {
            return;
        }
        target = Button.PRIMARY;
        primary = palette.get(index);
        editingSwatch = index;
        showColors();
    }

    @Override
    public void onSwatchAdded() {
        if (history == null) {
            return;
        }
        settle();
        List<Integer> palette = Palette.add(history.current().palette(), primary);
        editingSwatch = -1;
        commit(history.current().withPalette(palette));
        showColors();
    }

    @Override
    public void onSwatchRemoved(int index) {
        if (history == null || index < 0 || index >= history.current().palette().size()) {
            return;
        }
        settle();
        editingSwatch = -1;
        commit(history.current().withPalette(Palette.remove(history.current().palette(), index)));
        showColors();
    }

    @Override
    public void onSwatchMoved(int from, int to) {
        List<Integer> palette = history == null ? List.of() : history.current().palette();
        if (from < 0 || from >= palette.size() || from == to) {
            return;
        }
        settle();
        editingSwatch = -1;
        commit(history.current().withPalette(Palette.move(palette, from, to)));
        showColors();
    }

    @Override
    public void onPaletteSorted() {
        if (history == null) {
            return;
        }
        settle();
        editingSwatch = -1;
        commit(history.current().withPalette(Palette.sorted(history.current().palette())));
        showColors();
    }

    @Override
    public void onPaletteFromImage() {
        if (history == null) {
            return;
        }
        settle();
        List<Integer> palette = Palette.addAll(history.current().palette(),
                Palette.fromImage(history.current().composite()));
        commit(history.current().withPalette(palette));
    }

    @Override
    public void onPaletteCopied(Path png) {
        if (history == null) {
            return;
        }
        Optional<List<Integer>> palette = files.palette(host.root().orElse(null), png);
        if (palette.isEmpty()) {
            host.showMessage("Could not read the palette of " + png.getFileName());
            return;
        }
        settle();
        editingSwatch = -1;
        commit(history.current().withPalette(palette.get()));
        showColors();
    }

    // ----------------------------------------------------------------------------------------------------- layers

    @Override
    public void onLayerSelected(int index) {
        if (history == null || index < 0 || index >= sprite.layers().size() || index == sprite.active()) {
            return;
        }
        settle();
        Sprite before = history.current();
        Sprite selected = before.withActive(index);
        // Picking a layer is no edit: it changes the current state in place.
        history.replaceCurrent(selected);
        if (saved == before) {
            saved = selected;
        }
        sprite = selected;
        showLayers();
    }

    @Override
    public void onLayerAdded() {
        edit(Sprite::withNewLayer);
    }

    @Override
    public void onLayerDeleted() {
        edit(Sprite::withoutActiveLayer);
    }

    @Override
    public void onLayerDuplicated() {
        edit(Sprite::withDuplicatedLayer);
    }

    @Override
    public void onLayerMergedDown() {
        edit(Sprite::withActiveMergedDown);
    }

    @Override
    public void onLayerRenamed(int index, String name) {
        String trimmed = name == null ? "" : name.strip();
        if (history == null || trimmed.isEmpty() || index < 0 || index >= sprite.layers().size()) {
            showLayers();
            return;
        }
        edit(current -> current.withLayer(index, current.layers().get(index).withName(trimmed)));
    }

    @Override
    public void onLayerVisibilityChanged(int index, boolean visible) {
        if (history == null || index < 0 || index >= sprite.layers().size()) {
            return;
        }
        edit(current -> current.withLayer(index, current.layers().get(index).withVisible(visible)));
    }

    @Override
    public void onLayerOpacityChanged(int index, int opacity, boolean committed) {
        if (history == null || index < 0 || index >= sprite.layers().size()) {
            return;
        }
        settle();
        Sprite changed = history.current().withLayer(index, history.current().layers().get(index).withOpacity(opacity));
        if (committed) {
            commit(changed);
        } else {
            sprite = changed;
            view.showImage(sprite.composite());
        }
    }

    @Override
    public void onLayerMoved(int from, int to) {
        if (history == null || from < 0 || from >= sprite.layers().size() || from == to) {
            showLayers();
            return;
        }
        edit(current -> current.withLayerMoved(from, to));
    }

    // ------------------------------------------------------------------------------------------------------- edits

    @Override
    public void onUndo() {
        if (history == null || gesture != null) {
            return;
        }
        settle();
        sprite = history.undo();
        afterHistoryJump();
    }

    @Override
    public void onRedo() {
        if (history == null || gesture != null) {
            return;
        }
        settle();
        sprite = history.redo();
        afterHistoryJump();
    }

    private void afterHistoryJump() {
        if (selection.width() != sprite.width() || selection.height() != sprite.height()) {
            selection = Selection.none(sprite.width(), sprite.height());
        }
        editingSwatch = Math.min(editingSwatch, sprite.palette().size() - 1);
        showAll();
    }

    @Override
    public void onSelectAll() {
        if (history == null) {
            return;
        }
        settle();
        selection = Selection.all(sprite.width(), sprite.height());
        view.showSelection(selection);
    }

    @Override
    public void onDeselect() {
        if (history == null) {
            return;
        }
        settle();
        selection = Selection.none(sprite.width(), sprite.height());
        view.showSelection(selection);
    }

    @Override
    public void onDeleteSelection() {
        if (history == null || !canPaint()) {
            return;
        }
        settle();
        Pixels pixels = history.current().activeLayer().pixels().copy();
        if (selection.isEmpty()) {
            pixels.fill(Colors.TRANSPARENT);
        } else {
            selection.clear(pixels);
        }
        commit(history.current().withActivePixels(pixels));
    }

    @Override
    public void onCopy() {
        if (history == null) {
            return;
        }
        Pixels layer = sprite.activeLayer().pixels();
        view.copyToClipboard(selection.copyOf(layer).orElse(layer.copy()));
    }

    @Override
    public void onCut() {
        if (history == null || !canPaint()) {
            return;
        }
        onCopy();
        onDeleteSelection();
    }

    @Override
    public void onPaste(Pixels image) {
        if (history == null || !canPaint()) {
            return;
        }
        settle();
        Sprite base = history.current();
        Selection.Bounds at = selection.bounds().orElse(new Selection.Bounds(0, 0, 0, 0));
        int x = Math.clamp(at.x(), 0, Math.max(0, base.width() - image.width()));
        int y = Math.clamp(at.y(), 0, Math.max(0, base.height() - image.height()));
        floating = new Floating(image.copy(), x, y, base, true);
        Pixels pixels = base.activeLayer().pixels().copy();
        pixels.stamp(image, x, y);
        selection = Selection.rectangle(base.width(), base.height(), x, y, x + image.width() - 1,
                y + image.height() - 1);
        tool = Tool.MOVE;
        commit(base.withActivePixels(pixels));
        view.showSelection(selection);
        showTool();
    }

    @Override
    public void onFlip(boolean horizontal) {
        if (history == null) {
            return;
        }
        settle();
        Sprite current = history.current();
        if (selection.isEmpty()) {
            Sprite flipped = current;
            for (int i = 0; i < current.layers().size(); i++) {
                Pixels pixels = current.layers().get(i).pixels().copy();
                Raster.flip(pixels, selection, horizontal);
                flipped = flipped.withLayer(i, flipped.layers().get(i).withPixels(pixels));
            }
            commit(flipped);
            return;
        }
        if (!canPaint()) {
            return;
        }
        Pixels pixels = current.activeLayer().pixels().copy();
        Raster.flip(pixels, selection, horizontal);
        selection = Raster.flipSelection(selection, horizontal);
        commit(current.withActivePixels(pixels));
        view.showSelection(selection);
    }

    @Override
    public void onCanvasSize(int width, int height, double anchorX, double anchorY) {
        if (history == null || width < 1 || height < 1 || width > MAX_SIZE || height > MAX_SIZE) {
            return;
        }
        settle();
        Sprite current = history.current();
        if (width == current.width() && height == current.height()) {
            return;
        }
        int x = (int) Math.round((width - current.width()) * Math.clamp(anchorX, 0, 1));
        int y = (int) Math.round((height - current.height()) * Math.clamp(anchorY, 0, 1));
        selection = Selection.none(width, height);
        commit(current.resized(width, height, x, y));
        view.showSelection(selection);
    }

    private void edit(java.util.function.UnaryOperator<Sprite> change) {
        if (history == null) {
            return;
        }
        settle();
        commit(change.apply(history.current()));
    }

    /** Makes {@code next} a history step and shows it. */
    private void commit(Sprite next) {
        history.push(next);
        sprite = history.current();
        showHistoryState();
    }

    // ----------------------------------------------------------------------------------------------------- showing

    private Set<Integer> used() {
        return Palette.used(sprite.composite(), 4096);
    }

    private void showAll() {
        view.showSelection(selection);
        showHistoryState();
        showLayers();
        showTool();
        showColors();
    }

    private void showHistoryState() {
        view.showImage(sprite.composite());
        view.showPalette(sprite.palette(), used());
        showLayers();
        view.showUndoRedo(history.canUndo(), history.canRedo());
    }

    private void showLayers() {
        view.showLayers(sprite.layers().stream()
                .map(layer -> new LayerRow(layer.name(), layer.visible(), layer.opacity())).toList(), sprite.active());
    }

    private void showTool() {
        view.showTool(new ToolState(tool, brushSize, Set.copyOf(options)));
    }

    private void showColors() {
        view.showColors(new ColorState(primary, secondary, target, editingSwatch));
    }

    /** The sprite on screen, for tests. */
    Sprite sprite() {
        return sprite;
    }

    Selection selection() {
        return selection;
    }
}
