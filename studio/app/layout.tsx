import "@fontsource-variable/inter";
import "./style.css";
export const metadata = { title: "Creature Studio • Minecraft pack editor" };
export default function Layout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
