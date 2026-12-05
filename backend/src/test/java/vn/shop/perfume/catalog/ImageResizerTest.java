package vn.shop.perfume.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import vn.shop.perfume.shared.ApiException;

/** Unit test Thumbnailator: 3 kích thước đúng tỉ lệ, không phóng to ảnh nhỏ, PNG trong suốt giữ PNG. */
class ImageResizerTest {
    final ImageResizer resizer = new ImageResizer();

    static byte[] image(int w, int h, int type, String format) throws Exception {
        BufferedImage img = new BufferedImage(w, h, type);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(120, 40, 80));
        g.fillRect(0, 0, w / 2, h);
        g.dispose();
        var out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    @Test
    void jpegMakesThreeSizesKeepingAspect() throws Exception {
        var r = resizer.resize(image(2000, 1000, BufferedImage.TYPE_INT_RGB, "jpg"));
        assertThat(r).extracting(ImageResizer.Rendition::width).containsExactly(160, 600, 1200);
        assertThat(r).extracting(ImageResizer.Rendition::height).containsExactly(80, 300, 600);
        assertThat(r).allSatisfy(x -> assertThat(x.contentType()).isEqualTo("image/jpeg"));
        BufferedImage back = ImageIO.read(new ByteArrayInputStream(r.get(1).data()));
        assertThat(back.getWidth()).isEqualTo(600);
    }

    @Test
    void smallImageIsNotUpscaled() throws Exception {
        var r = resizer.resize(image(300, 200, BufferedImage.TYPE_INT_RGB, "png"));
        assertThat(r).extracting(ImageResizer.Rendition::width).containsExactly(160, 300, 300);
        assertThat(r.get(0).ext()).as("PNG không trong suốt -> JPEG cho nhẹ").isEqualTo("jpg");
    }

    @Test
    void transparentPngStaysPng() throws Exception {
        var r = resizer.resize(image(800, 800, BufferedImage.TYPE_INT_ARGB, "png"));
        assertThat(r).allSatisfy(x -> assertThat(x.ext()).isEqualTo("png"));
        assertThat(ImageIO.read(new ByteArrayInputStream(r.getFirst().data())).getColorModel().hasAlpha()).isTrue();
    }

    @Test
    void garbageIsRejected() {
        assertThatThrownBy(() -> resizer.resize("not an image".getBytes())).isInstanceOf(ApiException.class);
    }
}
