import ProductForm from "@/components/ProductForm";
import { PageHeader } from "@/components/admin/ui";

export default function NewProduct() {
  return (
    <div>
      <PageHeader title="Thêm sản phẩm" description="Điền thông tin, tải ảnh và thêm ít nhất một biến thể (dung tích) trước khi xuất bản." />
      <ProductForm />
    </div>
  );
}
