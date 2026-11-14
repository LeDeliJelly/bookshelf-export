package local.yul.bookshelfexport;
import android.content.*;
import android.util.AttributeSet;
import android.view.*;
import android.widget.*;
public final class ExportButton extends Button {
  public ExportButton(Context c, AttributeSet a) {
    super(c, a);
    setText("Download original");
    setAllCaps(false);
    setTextSize(12);
    setMinHeight(dp(44));
    setMinimumHeight(dp(44));
    setContentDescription("Download this book in its original format");
    setOnClickListener(new OnClickListener() {
      public void onClick(View v) {
        go();
      }
    });
  }
  private int dp(int n) {
    return (int) (n * getResources().getDisplayMetrics().density + .5f);
  }
  private int id(String name) {
    int id = getResources().getIdentifier(name, "id", getContext().getPackageName());
    return id != 0 ? id : getResources().getIdentifier(name, "id", "com.vitalsource.bookshelf");
  }
  private View titleView(ViewGroup g) {
    View t = g.findViewById(id("title"));
    return t == null ? g.findViewById(id("home_cover_title")) : t;
  }
  private View coverView(ViewGroup g) {
    for (String n : new String[] {"book_cover", "cover", "home_cover_img"}) {
      View v = g.findViewById(id(n));
      if (v != null)
        return v;
    }
    return null;
  }
  private ViewGroup row() {
    ViewParent p = getParent();
    while (p instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) p;
      if (titleView(g) != null && coverView(g) != null)
        return g;
      p = p.getParent();
    }
    return null;
  }
  private String title(ViewGroup g) {
    View t = titleView(g);
    return t instanceof TextView ? ((TextView) t).getText().toString() : "";
  }
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    postDelayed(new Runnable() {
      public void run() {
        ViewGroup g = row();
        if (g != null) {
          String title = title(g);
          String kind = ExportController.knownFormat(getContext(), title);
          if (kind != null)
            setText("Download " + kind.toUpperCase());
          else if (hasAccessCodeBadge(g)) {
            setVisibility(GONE);
            return;
          }
          setContentDescription(getText() + " for " + title);
        }
      }
    }, 700);
  }
  private boolean hasAccessCodeBadge(View v) {
    if (v instanceof TextView && "Access Code".contentEquals(((TextView) v).getText()))
      return true;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++)
        if (hasAccessCodeBadge(g.getChildAt(i)))
          return true;
    }
    return false;
  }
  private void go() {
    ViewGroup g = row();
    if (g == null) {
      Toast.makeText(getContext(), "Open the book to export it", Toast.LENGTH_SHORT).show();
      return;
    }
    ExportController.request(title(g));
    View cover = coverView(g);
    boolean clicked = cover != null && cover.performClick();
    if (!clicked) {
      View v = g;
      while (v != null && !clicked) {
        clicked = v.performClick();
        v = v.getParent() instanceof View ? (View) v.getParent() : null;
      }
    }
    if (!clicked) {
      ExportController.clearRequest();
      Toast.makeText(getContext(), "Open this book, then tap Download original", Toast.LENGTH_LONG)
          .show();
    }
  }
}
